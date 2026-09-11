package com.elaina.search.script.doctor;

import java.util.List;
import java.util.Map;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.utils.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于 LLM 的独立安全审核（A4.1 §9.5 AI_REVIEW）
 * <p>与生成角色隔离（不同模型/提示词），输出结构化 JSON；解析失败按"不安全"保守处理。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmScriptReviewer implements ScriptReviewer {

    private static final String REVIEW_SYSTEM_PROMPT = """
            你是独立的安全审核员，审核一段将在受限沙箱中执行的 JS 数据源脚本。
            只输出 JSON，不要多余文字，格式：{"safe": true|false, "reasons": ["..."]}

            判定为不安全（safe=false）的情形：
            - 尝试 Java 互操作/反射/类加载（Java/Packages/Class.forName/Runtime/System 等）
            - 文件/进程/网络底层访问、混淆代码、超长死循环或批量高频请求
            - 硬编码 Cookie/Token/密钥
            - allowedHosts 与实际访问域名不一致，或声明缺失
            - 输出结构不符合 items 契约（无法产出有效条目）
            若无法确定，判为不安全并说明原因。
            """;

    private final LlmProviderRegistry llmProviderRegistry;

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.REVIEWER);
    }

    @Override
    public ReviewVerdict review(String scriptContent) {
        LlmProvider provider = llmProviderRegistry.get(LlmRole.REVIEWER);
        ThrowUtils.throwIf(provider == null || !provider.available(),
                ErrorCode.OPERATION_ERROR, "审核模型不可用");
        String raw = provider.complete(REVIEW_SYSTEM_PROMPT, "待审脚本:\n```js\n" + scriptContent + "\n```");
        return parse(raw, provider.modelName());
    }

    /**
     * 容错解析：抽取首个 JSON 对象；解析失败按不安全处理
     */
    private ReviewVerdict parse(String raw, String model) {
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

    private String extractJsonObject(String raw) {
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
