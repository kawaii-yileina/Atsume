package com.elaina.search.service.content;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.dto.post.PostEsDTO;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.entity.content.Post;

import java.util.List;

/**
 * 帖子 ES 域服务：统一承载"写 ES（双写/同步任务）"与"读 ES（检索）"
 *
 * @author elaina
 */
public interface PostEsService {

    /**
     * 单条写入（双写路径，afterCommit 调用，失败仅告警不抛出）
     */
    void saveToEs(PostEsDTO postEsDTO);

    /**
     * 批量写入（同步任务路径，按 batchSize 分批 bulk，幂等 upsert）
     */
    void bulkSaveToEs(List<PostEsDTO> postEsDTOList, int batchSize);

    /**
     * 全量同步 MySQL → ES（重建索引场景使用，覆盖删除态）
     */
    long fullSyncToEs();

    /**
     * 增量同步：同步 update_time 晚于指定时间的变更（含逻辑删除）
     *
     * @return 本次同步条数
     */
    long incSyncByTime(java.time.LocalDateTime minUpdateTime);

    /**
     * ES 全文检索帖子
     */
    IPage<Post> searchFromEs(PostQueryRequest queryRequest);

    /**
     * 累计 ES 写入失败条数（可观测指标：索引异常时不至于静默丢数据）
     */
    long getWriteFailureCount();
}
