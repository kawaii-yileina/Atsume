package com.elaina.search.utils.security;

/**
 * 推理模型兼容：剥离响应起始处的 {@code <think>...</think>} 块。
 * 部分 OpenAI 兼容服务（MiniMax、经网关代理的 DeepSeek-R1 类）会把思考内容以
 * {@code <think>} 标签内联在 content 字段返回。这里只剥"起始处的完整 think 块"：
 * 正文中间出现的 {@code <think>} 不动；起始处未闭合的 think 块视为"正文根本没生成"，
 * 直接丢弃以便上层走空回复兜底。
 *
 * @author elaina
 */
public final class ThinkTagUtils {

    private static final String OPEN_TAG = "<think>";
    private static final String CLOSE_TAG = "</think>";

    private ThinkTagUtils() {
    }

    /**
     * 非流式：剥离字符串起始处的完整 think 块
     */
    public static String stripLeadingThinkBlock(String text) {
        if (text == null) {
            return null;
        }
        LeadingThinkTagStripper stripper = new LeadingThinkTagStripper();
        return stripper.push(text) + stripper.flush();
    }

    /**
     * 流式剥离器：在能确定"开头不是 think 块"之前先缓冲，不向外发出任何文本。
     */
    public static final class LeadingThinkTagStripper {

        private enum State {
            DETECTING, INSIDE_THINK, PASSTHROUGH
        }

        private State state = State.DETECTING;

        private final StringBuilder pending = new StringBuilder();

        /**
         * 送入一段增量文本，返回可安全并入正文的部分（可能为空串，表示仍在缓冲判断）。
         */
        public String push(String chunk) {
            if (chunk == null || chunk.isEmpty()) {
                return "";
            }
            if (state == State.PASSTHROUGH) {
                return chunk;
            }
            pending.append(chunk);
            String text = pending.toString();

            if (state == State.DETECTING) {
                int i = 0;
                while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
                    i++;
                }
                String rest = text.substring(i);
                if (rest.length() < OPEN_TAG.length()) {
                    if (OPEN_TAG.startsWith(rest)) {
                        return ""; // 还无法判断，继续缓冲
                    }
                    state = State.PASSTHROUGH;
                    pending.setLength(0);
                    return text;
                }
                if (!rest.startsWith(OPEN_TAG)) {
                    state = State.PASSTHROUGH;
                    pending.setLength(0);
                    return text;
                }
                state = State.INSIDE_THINK;
            }

            // state == INSIDE_THINK：等待闭合标签
            int closeIndex = text.indexOf(CLOSE_TAG);
            if (closeIndex < 0) {
                return "";
            }
            state = State.PASSTHROUGH;
            String afterClose = text.substring(closeIndex + CLOSE_TAG.length()).replaceFirst("^\\s+", "");
            pending.setLength(0);
            return afterClose;
        }

        /**
         * 流结束时调用：未闭合的 think 块丢弃（正文没生成），其余缓冲原样返回。
         */
        public String flush() {
            String out = state == State.INSIDE_THINK ? "" : pending.toString();
            pending.setLength(0);
            state = State.PASSTHROUGH;
            return out;
        }
    }
}
