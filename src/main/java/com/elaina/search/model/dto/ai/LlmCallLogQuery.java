package com.elaina.search.model.dto.ai;

import java.time.LocalDateTime;

/**
 * 模型调用查询条件。
 *
 * 分页参数在构造时收敛：页码最小为 1，每页最多 100 条，避免调试接口一次拉取过多正文。
 *
 * @author elaina
 */
public record LlmCallLogQuery(Long taskId, Long revisionId, String sessionKey, String role,
                              String status, LocalDateTime from, LocalDateTime to,
                              long current, long pageSize) {

    private static final long MAX_PAGE_SIZE = 100L;

    private static final long DEFAULT_PAGE_SIZE = 20L;

    public LlmCallLogQuery {
        current = Math.max(current, 1L);
        pageSize = pageSize <= 0 ? DEFAULT_PAGE_SIZE : Math.min(pageSize, MAX_PAGE_SIZE);
    }
}
