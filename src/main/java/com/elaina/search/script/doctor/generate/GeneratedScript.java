package com.elaina.search.script.doctor.generate;

/**
 * 脚本生成结果
 *
 * @param content    脚本原文
 * @param model      使用的模型
 * @param durationMs 耗时（毫秒）
 * @author elaina
 */
public record GeneratedScript(String content, String model, long durationMs) {
}
