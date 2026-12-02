package com.elaina.search.script.doctor.review;

import java.util.List;
import java.util.Map;

import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.utils.text.JsonUtils;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 审核结论解析器：从模型输出中抽取 JSON 对象并解析为 {@link ReviewVerdict}。
 *
 * 模型偶尔会加代码围栏、在 JSON 前后写解释、或在字符串里带未转义换行。
 * 解析前会剥离围栏、按括号配对截取完整对象并修正未转义控制字符；
 * 仍然无法解析时抛出 {@link ScriptReviewException}，由调用方按“输出不合法”重试或停止。
 *
 * @author elaina
 */
@Slf4j
public final class ReviewVerdictParser {

    private ReviewVerdictParser() {
    }

    /**
     * 解析审核结论
     *
     * @throws ScriptReviewException 输出里没有可解析的 JSON，或缺少 safe 字段
     */
    public static ReviewVerdict parse(String raw, String model) {
        String json = extractJsonObject(raw);
        if (json == null) {
            throw new ScriptReviewException(FailureCause.MODEL_OUTPUT_INVALID,
                    "审核输出没有 JSON 对象: " + StringUtils.abbreviate(raw, 200));
        }
        Map<String, Object> map = toMap(json, raw);
        Object safeValue = map.get("safe");
        Boolean safe = asBoolean(safeValue);
        if (safe == null) {
            throw new ScriptReviewException(FailureCause.MODEL_OUTPUT_INVALID,
                    "审核输出缺少 safe 字段: " + StringUtils.abbreviate(raw, 200));
        }
        List<String> reasons = map.get("reasons") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        return new ReviewVerdict(safe, reasons, model);
    }

    private static Map<String, Object> toMap(String json, String raw) {
        try {
            return JsonUtils.toMap(sanitize(json), String.class, Object.class);
        } catch (RuntimeException first) {
            // 少见格式问题：字符串外多余的尾逗号
            String repaired = sanitize(json).replaceAll(",\\s*([}\\]])", "$1");
            try {
                return JsonUtils.toMap(repaired, String.class, Object.class);
            } catch (RuntimeException second) {
                log.warn("review output parse failed: {}", first.getMessage());
                throw new ScriptReviewException(FailureCause.MODEL_OUTPUT_INVALID,
                        "审核输出不是合法 JSON: " + StringUtils.abbreviate(raw, 200), second);
            }
        }
    }

    private static Boolean asBoolean(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            if ("true".equalsIgnoreCase(text.trim())) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(text.trim())) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    /**
     * 截取第一个完整的 JSON 对象；输出被截断时补上缺失的右括号再试一次
     */
    private static String extractJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.replaceAll("```[a-zA-Z]*", "");
        int start = text.indexOf('{');
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (ch == '\\') {
                    escaped = true;
                } else if (ch == '"') {
                    inString = false;
                }
                continue;
            }
            if (ch == '"') {
                inString = true;
            } else if (ch == '{') {
                depth++;
            } else if (ch == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }
        // 输出被截断：尽量补全右括号，解析仍失败会按输出不合法处理
        int lastBrace = text.lastIndexOf('}');
        if (lastBrace > start) {
            return text.substring(start, lastBrace + 1);
        }
        return text.substring(start) + "}".repeat(Math.max(depth, 1));
    }

    /**
     * 修正字符串里未转义的控制字符：JSON 不允许字符串内出现裸换行、制表符等
     */
    private static String sanitize(String json) {
        StringBuilder builder = new StringBuilder(json.length() + 16);
        boolean inString = false;
        boolean escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                    builder.append(ch);
                    continue;
                }
                if (ch == '\\') {
                    escaped = true;
                    builder.append(ch);
                    continue;
                }
                if (ch == '"') {
                    inString = false;
                    builder.append(ch);
                    continue;
                }
                if (ch < 0x20) {
                    switch (ch) {
                        case '\n' -> builder.append("\\n");
                        case '\r' -> {
                        }
                        case '\t' -> builder.append("\\t");
                        default -> {
                        }
                    }
                    continue;
                }
                builder.append(ch);
                continue;
            }
            if (ch == '"') {
                inString = true;
            }
            builder.append(ch);
        }
        return builder.toString();
    }
}
