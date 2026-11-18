package com.elaina.search.script.doctor.pipeline;

/**
 * 脚本开发流水线结果
 *
 * @param success    是否产出可用脚本
 * @param revisionId 最终修订版本 id（可能为 null）
 * @param message    结果说明
 * @author elaina
 */
public record PipelineResult(boolean success, Long revisionId, String message) {
}
