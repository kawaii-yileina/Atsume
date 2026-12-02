package com.elaina.search.script.doctor.review;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.script.doctor.pipeline.FailureCause;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于 LLM 的独立安全审核（A4.1 §9.5 AI_REVIEW）。
 *
 * 审核器调用失败归模型服务不可用，输出无法解析归输出不合法。
 * 两者都抛出 {@link ScriptReviewException}，不再把基础设施问题判定成“脚本不安全”。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmScriptReviewer implements ScriptReviewer {

    private static final String REVIEW_SYSTEM_PROMPT = """
            你是独立的安全审核员，评审一个即将进入沙箱执行的 JS 数据源脚本。
            只输出 JSON，不要解释文字，格式：{"safe": true|false, "reasons": ["..."]}

            判断为不安全（safe=false）的情形：
            - 调用 Java 反射/文件/进程/网络底层，如 Java/Packages/Class.forName/Runtime/System 等
            - 文件/网络/进程底层访问、无限循环或明显死循环
            - 硬编码 Cookie/Token/密钥
            - allowedHosts 与实际访问域名不一致，或声明缺失
            - 输出结构不符合 items 约定，无法产出有效条目
            - searchType 是 anime 时缺少 detail 函数，或 detail 返回的 units[].url 是详情页、播放页、
              播放器 iframe 或其他中间页，而不是可播放的视频直链
            若无法确定，判为不安全并说明原因。
""";

    /**
     * 输出不合法后使用的紧凑提示词：限制原因条数和长度，降低再次截断的概率
     */
    private static final String COMPACT_SYSTEM_PROMPT = """
            你是独立的安全审核员。只输出一个 JSON 对象，不要解释、不要代码块。
            格式：{"safe": true|false, "reasons": ["不超过 3 条，每条不超过 30 字，单行"]}
            判为不安全：Java 反射/文件/进程、硬编码密钥、allowedHosts 与实际访问不一致、无限循环。
            无法确定时输出 {"safe": false, "reasons": ["无法确定"]}。
""";

    private final LlmProviderRegistry llmProviderRegistry;

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.REVIEWER);
    }

    @Override
    public ReviewVerdict review(String scriptContent) {
        return review(scriptContent, false, null);
    }

    @Override
    public ReviewVerdict review(String scriptContent, boolean compact) {
        return review(scriptContent, compact, null);
    }

    @Override
    public ReviewVerdict review(String scriptContent, boolean compact, TaskTokenBudget budget) {
        LlmProvider provider = llmProviderRegistry.get(LlmRole.REVIEWER);
        if (provider == null || !provider.available()) {
            throw new ScriptReviewException(FailureCause.MODEL_UNAVAILABLE, "审核模型不可用");
        }
        String systemPrompt = compact ? COMPACT_SYSTEM_PROMPT : REVIEW_SYSTEM_PROMPT;
        LlmProvider.Completion completion;
        try {
            completion = provider.completeWithUsage(systemPrompt,
                    "待审脚本:\n```js\n" + scriptContent + "\n```");
        } catch (RuntimeException e) {
            log.warn("review model call failed, model={}, reason={}",
                    provider.modelName(), StringUtils.abbreviate(e.getMessage(), 200));
            throw new ScriptReviewException(FailureCause.MODEL_UNAVAILABLE,
                    "审核模型调用失败: " + StringUtils.abbreviate(e.getMessage(), 200), e);
        }
        if (budget != null) {
            budget.consume(completion.usage());
        }
        log.info("review model call completed, model={}, input={}, output={}",
                provider.modelName(), completion.usage().inputTokens(),
                completion.usage().outputTokens());
        return ReviewVerdictParser.parse(completion.text(), provider.modelName());
    }
}
