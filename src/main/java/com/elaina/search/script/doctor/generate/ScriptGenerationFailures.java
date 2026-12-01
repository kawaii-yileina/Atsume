package com.elaina.search.script.doctor.generate;

import org.apache.commons.lang3.StringUtils;

/**
 * 把生成阶段的异常翻译成用户能看懂的原因。
 *
 * 模型调用失败的原始消息常常只有状态码或框架异常名，直接透传会让用户以为模型坏了；
 * 这里统一补上"模型调用失败"的上下文并限制长度，完整的排查线索仍保留在日志里。
 *
 * @author elaina
 */
public final class ScriptGenerationFailures {

    private ScriptGenerationFailures() {
    }

    /**
     * 生成失败原因；无法识别时保留原始消息，避免丢失排查线索。
     */
    public static String describe(RuntimeException error) {
        String message = error == null ? "" : StringUtils.defaultIfBlank(error.getMessage(), "");
        if (StringUtils.isBlank(message)) {
            return "模型调用失败：未知错误";
        }
        return "模型调用失败：" + StringUtils.abbreviate(message, 200);
    }
}
