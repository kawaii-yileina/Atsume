package com.elaina.search.script.doctor.review;

import java.util.List;
import java.util.Map;

import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

/**
 * 审核结论解析器：从模型输出中抽取首个 JSON 对象并解析为 {@link ReviewVerdict}。
 * 供流水线 AI 审核与子 Agent 审查共用，避免两份解析逻辑漂移。
 *
 * @author elaina
 */
@Slf4j
public final class ReviewVerdictParser {

    private ReviewVerdictParser() {
    }

    /**
     * 容错解析：解析失败按"不安全"处理
     */
    public static ReviewVerdict parse(String raw, String model) {
        String json = extractJsonObject(raw);
        if (json != null) {
            try {
                Map<String, Object> map = JsonUtils.toMap(json, String.class, Object.class);
                boolean safe = Boolean.TRUE.equals(map.get("safe"));
                List<String> reasons = map.get("reasons") instanceof List<?> list
                        ? list.stream().map(String::valueOf).toList()
                        : List.of();
                return new ReviewVerdict(safe, reasons, model);
            } catch (RuntimeException e) {
                log.warn("review output parse failed: {}", e.getMessage());
            }
        }
        return new ReviewVerdict(false,
                List.of("审核输出无法解析，按不安全处理: " + StrUtil.maxLength(raw, 200)), model);
    }

    private static String extractJsonObject(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        return raw.substring(start, end + 1);
    }
}
