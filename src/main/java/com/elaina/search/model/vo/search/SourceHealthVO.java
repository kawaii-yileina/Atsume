package com.elaina.search.model.vo.search;

import java.time.LocalDateTime;

/**
 * 来源健康状态（来源健康闭环）
 *
 * @param type                搜索类型
 * @param name                来源标识（脚本名）
 * @param displayName         展示名
 * @param score               健康分（0-100，兼容字段）
 * @param status              HEALTHY / WATCH / DEGRADED / UNAVAILABLE / VERIFICATION
 * @param failureCount        连续搜索失败次数
 * @param lastSuccessTime     最近一次任一阶段成功时间
 * @param lastFailureTime     最近一次失败时间
 * @param lastFailureStage    SEARCH / DETAIL / PLAYBACK
 * @param lastFailureKind     NETWORK / SITE / RATE_LIMIT / AUTH / PARSE / SCRIPT / UNKNOWN
 * @param lastFailureReason   已脱敏的失败摘要
 * @param verificationPending 最近一次失败是否由人机验证触发
 * @author elaina
 */
public record SourceHealthVO(String type, String name, String displayName,
                             int score, String status, int failureCount,
                             LocalDateTime lastSuccessTime, LocalDateTime lastFailureTime,
                             String lastFailureStage, String lastFailureKind,
                             String lastFailureReason, boolean verificationPending) {
}
