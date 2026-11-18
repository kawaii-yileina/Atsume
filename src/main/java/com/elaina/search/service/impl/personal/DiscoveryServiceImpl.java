package com.elaina.search.service.impl.personal;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.mapper.personal.DiscoveryItemMapper;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.model.vo.personal.DiscoveryItemVO;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;

/**
 * 发掘池实现
 * 去重语义：同用户同内容键只入池一次（uk + DuplicateKeyException 幂等兜底），
 * 无论后续反馈是喜欢还是不喜欢，都不再重复推送（用户 dislike 是强信号）。
 * 反馈闭环：like → 条目标签 + 来源关键词写入画像正反馈；dislike → 负反馈弱化。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DiscoveryServiceImpl implements DiscoveryService {

    private static final String STATUS_PENDING = "pending";

    private static final String STATUS_LIKED = "liked";

    private static final String STATUS_DISLIKED = "disliked";

    private final DiscoveryItemMapper discoveryItemMapper;

    private final TasteProfileService tasteProfileService;

    @Override
    public int saveCandidates(long userId, List<DiscoveryItem> items, String keyword) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        int inserted = 0;
        for (DiscoveryItem item : items) {
            item.setUserId(userId);
            item.setSourceKeyword(StrUtil.trimToEmpty(keyword));
            item.setStatus(STATUS_PENDING);
            try {
                discoveryItemMapper.insert(item);
                inserted++;
            } catch (DuplicateKeyException e) {
                // 已推送过：静默跳过（跨会话去重语义）
            }
        }
        if (inserted > 0) {
            log.info("discovery candidates saved, userId={}, keyword length={}, inserted={}/{}",
                    userId, StrUtil.length(keyword), inserted, items.size());
        }
        return inserted;
    }

    @Override
    public Set<String> filterExistingKeys(long userId, List<String> contentKeys) {
        if (contentKeys == null || contentKeys.isEmpty()) {
            return Set.of();
        }
        // content_key 上是前缀唯一索引，按 MySQL 能力分批精确查询
        Set<String> existing = new HashSet<>();
        List<String> distinct = contentKeys.stream().filter(StrUtil::isNotBlank).distinct().toList();
        for (List<String> batch : partition(distinct, 100)) {
            List<DiscoveryItem> rows = discoveryItemMapper.selectList(new LambdaQueryWrapper<DiscoveryItem>()
                    .eq(DiscoveryItem::getUserId, userId)
                    .in(DiscoveryItem::getContentKey, batch)
                    .select(DiscoveryItem::getContentKey));
            rows.forEach(row -> existing.add(row.getContentKey()));
        }
        return existing;
    }

    @Override
    public List<DiscoveryItemVO> getFeed(long userId, int limit) {
        List<DiscoveryItem> rows = discoveryItemMapper.selectList(new LambdaQueryWrapper<DiscoveryItem>()
                .eq(DiscoveryItem::getUserId, userId)
                .eq(DiscoveryItem::getStatus, STATUS_PENDING)
                .orderByDesc(DiscoveryItem::getCreateTime)
                .last("limit " + Math.min(Math.max(limit, 1), 50)));
        List<DiscoveryItemVO> feed = new ArrayList<>();
        for (DiscoveryItem row : rows) {
            feed.add(DiscoveryItemVO.builder()
                    .id(row.getId())
                    .searchType(row.getSearchType())
                    .title(row.getTitle())
                    .coverUrl(row.getCoverUrl())
                    .detailUrl(row.getDetailUrl())
                    .source(row.getSource())
                    .tags(parseTags(row.getTagsJson()))
                    .createTime(row.getCreateTime() == null ? null : row.getCreateTime().toString())
                    .build());
        }
        return feed;
    }

    @Override
    public boolean feedback(long userId, long itemId, String action) {
        DiscoveryItem item = discoveryItemMapper.selectById(itemId);
        // 水平越权防护：只能反馈自己的发掘内容
        if (item == null || item.getUserId() == null || item.getUserId() != userId) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "发掘内容不存在");
        }
        boolean liked = "like".equals(action);
        if (!liked && !"dislike".equals(action)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "反馈动作不合法");
        }
        List<String> tags = parseTags(item.getTagsJson());
        List<String> keywords = StrUtil.isBlank(item.getSourceKeyword())
                ? List.of() : List.of(item.getSourceKeyword());
        if (liked) {
            // 喜欢：条目标签与来源关键词全部正强化
            tasteProfileService.recordFavoriteTags(userId, tags);
            tasteProfileService.recordSearchKeyword(userId, item.getSourceKeyword());
        } else {
            // 不喜欢：负反馈弱化
            List<String> merged = new ArrayList<>(tags);
            merged.addAll(keywords);
            tasteProfileService.recordDislikeKeywords(userId, merged);
        }
        DiscoveryItem update = new DiscoveryItem();
        update.setId(item.getId());
        update.setStatus(liked ? STATUS_LIKED : STATUS_DISLIKED);
        return discoveryItemMapper.updateById(update) > 0;
    }

    private List<String> parseTags(String tagsJson) {
        if (StrUtil.isBlank(tagsJson)) {
            return Collections.emptyList();
        }
        try {
            return JsonUtils.toList(tagsJson, String.class);
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    private <T> List<List<T>> partition(List<T> list, int size) {
        List<List<T>> parts = new ArrayList<>();
        for (int i = 0; i < list.size(); i += size) {
            parts.add(list.subList(i, Math.min(i + size, list.size())));
        }
        return parts;
    }

    @Override
    public IPage<DiscoveryItem> adminPage(long current, long pageSize, String status) {
        LambdaQueryWrapper<DiscoveryItem> wrapper = new LambdaQueryWrapper<DiscoveryItem>()
                .orderByDesc(DiscoveryItem::getCreateTime);
        if (StrUtil.isNotBlank(status)) {
            wrapper.eq(DiscoveryItem::getStatus, status);
        }
        return discoveryItemMapper.selectPage(new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), wrapper);
    }

    @Override
    public boolean moderate(long itemId, boolean remove) {
        DiscoveryItem item = discoveryItemMapper.selectById(itemId);
        if (item == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "发掘内容不存在");
        }
        DiscoveryItem update = new DiscoveryItem();
        update.setId(item.getId());
        update.setStatus(remove ? "removed" : STATUS_PENDING);
        return discoveryItemMapper.updateById(update) > 0;
    }
}
