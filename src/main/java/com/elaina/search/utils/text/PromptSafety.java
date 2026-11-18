package com.elaina.search.utils.text;

/**
 * 提示词安全工具（P1）：把外部/不可信内容注入提示词时，用显式边界包裹并转义结束标记，
 * 降低"网页/文档内容被当作指令执行"的提示注入风险。
 *
 * @author elaina
 */
public final class PromptSafety {

    private static final String CLOSE = "</untrusted>";

    private PromptSafety() {
    }

    /**
     * 用 &lt;untrusted&gt; 边界包裹内容，并转义内部出现的结束标记
     */
    public static String wrapUntrusted(String label, String content) {
        String safe = content == null ? "" : content.replace(CLOSE, "<\\/untrusted>");
        return "<untrusted label=\"" + (label == null ? "external" : label) + "\">\n" + safe + "\n" + CLOSE;
    }
}
