package com.elaina.search.service.impl.content;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.esdao.PostEsDao;
import com.elaina.search.mapper.content.PostMapper;
import com.elaina.search.model.dto.post.PostEsDTO;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.service.content.PostEsService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import co.elastic.clients.elasticsearch._types.query_dsl.Operator;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType;

/**
 * 帖子 ES 域服务实现
 * 写路径：双写 / 定时增量 / 全量重建，全部收敛到 bulk upsert，按 id 幂等；
 * 读路径：NativeQuery 构建多条件检索（Builder 链式，符合编码要求 §5.2 建造者模式要求）。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PostEsServiceImpl implements PostEsService {

    /**
     * 全量同步下界：早于所有业务数据，等价于"无时间过滤"，用于复用含逻辑删除的查询
     */
    private static final LocalDateTime FULL_SYNC_MIN_UPDATE_TIME = LocalDateTime.of(1970, 1, 1, 0, 0);

    private final PostEsDao postEsDao;

    private final PostMapper postMapper;

    private final ElasticsearchTemplate elasticsearchTemplate;

    /**
     * ES 写入失败计数（双写 + 同步任务），用于观测静默丢数据，避免"索引为空但无人知"
     */
    private final AtomicLong writeFailureCount = new AtomicLong();

    // ==================== 写路径 ====================

    @Override
    public void saveToEs(PostEsDTO postEsDTO) {
        try {
            postEsDao.save(postEsDTO);
        } catch (Exception e) {
            // 双写失败不允许影响主业务：告警后交由定时增量任务兜底补偿
            long failures = writeFailureCount.incrementAndGet();
            log.error("dual write to es failed, postId={}, totalFailures={}",
                    postEsDTO == null ? null : postEsDTO.getId(), failures, e);
        }
    }

    @Override
    public void bulkSaveToEs(List<PostEsDTO> postEsDTOList, int batchSize) {
        if (CollUtil.isEmpty(postEsDTOList)) {
            return;
        }
        int safeBatchSize = Math.max(batchSize, 1);
        int total = postEsDTOList.size();
        log.info("bulk save to es start, total={}, batchSize={}", total, safeBatchSize);
        for (int i = 0; i < total; i += safeBatchSize) {
            int end = Math.min(i + safeBatchSize, total);
            List<PostEsDTO> batch = postEsDTOList.subList(i, end);
            try {
                postEsDao.saveAll(batch);
                log.info("bulk save to es, from={} to={}", i, end);
            } catch (Exception e) {
                // 单批失败记录告警，后续批次继续；遗漏数据由下一轮增量任务补偿
                long failures = writeFailureCount.addAndGet(end - i);
                log.error("bulk save to es failed, from={} to={}, totalFailures={}", i, end, failures, e);
            }
        }
        log.info("bulk save to es end, total={}", total);
    }

    @Override
    public long fullSyncToEs() {
        // 全量同步：从 MySQL 分页拉取全部记录（含逻辑删除，走 listPostWithDelete 绕过 @TableLogic），
        // 保证 ES 与库最终一致、删除态也能回写到 ES
        long total = 0;
        long current = 1;
        long pageSize = 1000;
        Page<Post> page;
        do {
            page = postMapper.listPostWithDelete(new Page<>(current, pageSize), FULL_SYNC_MIN_UPDATE_TIME);
            List<PostEsDTO> dtoList = page.getRecords().stream()
                    .map(PostEsDTO::objToDto)
                    .toList();
            bulkSaveToEs(dtoList, 500);
            total += dtoList.size();
            current++;
        } while (page.getRecords().size() == pageSize);
        log.info("full sync to es finished, total={}", total);
        return total;
    }

    @Override
    public long incSyncByTime(LocalDateTime minUpdateTime) {
        // 分页拉取窗口内的变更记录（含逻辑删除，PostMapper.listPostWithDelete 不走 @TableLogic）
        long total = 0;
        long current = 1;
        long pageSize = 1000;
        Page<Post> page;
        do {
            page = postMapper.listPostWithDelete(new Page<>(current, pageSize), minUpdateTime);
            List<PostEsDTO> dtoList = page.getRecords().stream()
                    .map(PostEsDTO::objToDto)
                    .toList();
            bulkSaveToEs(dtoList, 500);
            total += dtoList.size();
            current++;
        } while (page.getRecords().size() == pageSize);
        return total;
    }

    // ==================== 读路径 ====================

    @Override
    public IPage<Post> searchFromEs(PostQueryRequest queryRequest) {
        queryRequest.clamp();
        long current = Math.max(queryRequest.getCurrent(), 1);
        long pageSize = queryRequest.getPageSize();
        String searchText = queryRequest.getSearchText();

        // 1. 构建查询：关键词命中 title 或 content（match，should 取相关性得分）
        Query boolQuery = Query.of(q -> q.bool(b -> {
            if (StringUtils.isNotBlank(searchText)) {
                b.should(s -> s.multiMatch(m -> m
                        .fields("title", "content")
                        .query(searchText)
                        .type(TextQueryType.BestFields)
                        .operator(Operator.Or)));
                // bool 中存在 filter 时 should 默认非必需（minimum_should_match=0），
                // 不显式设置会导致关键词退化为排序加权而非过滤条件，返回大量无关帖子
                b.minimumShouldMatch("1");
            }
            // 2. 过滤条件：标签精确匹配 + 作者过滤 + 过滤逻辑删除
            if (CollectionUtils.isNotEmpty(queryRequest.getTags())) {
                b.filter(f -> f.terms(t -> t.field("tags")
                        .terms(v -> v.value(queryRequest.getTags().stream()
                                .map(co.elastic.clients.elasticsearch._types.FieldValue::of)
                                .toList()))));
            }
            if (queryRequest.getUserId() != null) {
                b.filter(f -> f.term(t -> t.field("userId").value(queryRequest.getUserId())));
            }
            b.filter(f -> f.term(t -> t.field("isDelete").value(0)));
            return b;
        }));

        NativeQuery nativeQuery = NativeQuery.builder()
                .withQuery(boolQuery)
                // 3. 排序：有关键词走相关性得分，否则按热度
                .withSort(StringUtils.isNotBlank(searchText)
                        ? Sort.unsorted()
                        : Sort.by(Sort.Direction.DESC, "thumbCount"))
                .withPageable(PageRequest.of((int) current - 1, (int) pageSize))
                .build();

        SearchHits<PostEsDTO> searchHits = elasticsearchTemplate.search(nativeQuery, PostEsDTO.class);
        List<Post> postList = searchHits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(PostEsDTO::toObj)
                .toList();
        IPage<Post> resultPage = new Page<>(current, pageSize, searchHits.getTotalHits());
        resultPage.setRecords(postList);
        return resultPage;
    }

    @Override
    public long getWriteFailureCount() {
        return writeFailureCount.get();
    }
}
