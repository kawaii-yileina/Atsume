package com.elaina.search.utils.text;

/**
 * 模型 JSON 输出的文本级修复。
 *
 * 模型经常把页面原文里的英文双引号直接抄进 JSON 字符串，导致结构在引号处断开。
 * 这里不尝试补全缺失结构，只做两件确定的事：把字符串内部未转义的英文双引号转义，
 * 以及把字符串内部的裸控制字符转成合法转义。解析成功与否仍由调用方判断。
 *
 * @author elaina
 */
public final class JsonTextRepair {

    private JsonTextRepair() {
    }

    /**
     * 转义字符串内部未转义的英文双引号和控制字符。
     *
     * 判断一个双引号是否为字符串结束符时，向后看第一个非空白字符：
     * 只有逗号、冒号、右花括号、右方括号或文本结尾才视为结束，
     * 其余情况说明这是页面原文里的引号，必须转义。
     *
     * @param text 模型原始输出中的 JSON 文本
     * @return 修复后的文本；没有需要修复的内容时原样返回
     */
    public static String escapeInnerQuotes(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        StringBuilder repaired = new StringBuilder(text.length() + 16);
        boolean inString = false;
        boolean escaped = false;
        for (int index = 0; index < text.length(); index++) {
            char current = text.charAt(index);
            if (!inString) {
                repaired.append(current);
                if (current == '"') {
                    inString = true;
                    escaped = false;
                }
                continue;
            }
            if (escaped) {
                repaired.append(current);
                escaped = false;
                continue;
            }
            switch (current) {
                case '\\' -> {
                    repaired.append(current);
                    escaped = true;
                }
                case '"' -> {
                    if (isClosingQuote(text, index)) {
                        repaired.append(current);
                        inString = false;
                    } else {
                        repaired.append("\\\"");
                    }
                }
                case '\n' -> repaired.append("\\n");
                case '\r' -> repaired.append("\\r");
                case '\t' -> repaired.append("\\t");
                default -> {
                    if (current < 0x20) {
                        repaired.append(String.format("\\u%04x", (int) current));
                    } else {
                        repaired.append(current);
                    }
                }
            }
        }
        return repaired.toString();
    }

    /**
     * 判断当前位置的双引号是否结束字符串。
     */
    private static boolean isClosingQuote(String text, int quoteIndex) {
        for (int index = quoteIndex + 1; index < text.length(); index++) {
            char next = text.charAt(index);
            if (Character.isWhitespace(next)) {
                continue;
            }
            return next == ',' || next == ':' || next == '}' || next == ']';
        }
        return true;
    }
}
