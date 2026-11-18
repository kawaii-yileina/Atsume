package com.elaina.search.model.vo.search;

/**
 * 来源健康状态（A4.2 源健康分降级展示）
 *
 * @param type         搜索类型
 * @param name         来源标识（脚本名）
 * @param displayName  展示名
 * @param score        健康分（0-100，连续失败越多分越低）
 * @param status       DEGRADED（暂时降级）/ UNAVAILABLE（本轮已跳过）
 * @param failureCount 连续失败次数
 * @author elaina
 */
public record SourceHealthVO(String type, String name, String displayName,
                             int score, String status, int failureCount) {
}
