package com.elaina.search.ai.runtime.context.compaction;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 基于大模型的上下文摘要器。
 *
 * 检查点按固定小标题输出，便于模型继续使用时按段查找；上一份检查点作为增量更新的底稿，
 * 避免每次压缩都从零开始、丢掉早期结论。每次调用都从注册表重新取提供者，
 * 配置热更新后立即生效；模型未配置或不可用时返回空摘要，由压缩器回退到裁剪。
 *
 * @author elaina
 */
@Slf4j
public class LlmContextSummarizer implements ContextSummarizer {

    /**
     * 摘要提示词：固定分段保留任务目标、事实、操作结果、失败结论、待办和关键证据。
     *
     * 分段结构参考成熟 Agent 的压缩检查点：模型继续工作时按需读取某一段，
     * 不必重新理解整段自由文本；没有内容的段落写「无」，防止模型自行省略段落。
     */
    private static final String SYSTEM_PROMPT = """
            你是对话压缩器。把较早的对话整理成一份可继续使用的检查点，只输出检查点正文。
            按下面固定小标题输出；没有内容的标题写「无」：
            ## 任务目标与约束
            ## 已确认事实
            ## 已执行操作与结果
            ## 失败与结论
            ## 待办
            ## 关键地址与字段
            规则：
            - 「已确认事实」只写有证据的内容，没有证据的写「未确认」。
            - 地址、选择器、接口字段、状态码、脚本名和错误原文必须逐字保留，不要改写或省略。
            - 如果提供了上一份检查点，以它为底稿增量更新：保留仍然有效的内容，补充新事实，删除已被推翻的结论。
            - 合并重复信息，不要输出寒暄、过程说明和「以上」之类的套话。
            """;

    private static final String LENGTH_RULE = "检查点长度上限约 %d token。\n\n";

    private static final String PREVIOUS_SECTION = "【上一份检查点（在此基础上增量更新）】\n%s\n\n";

    private static final String TRANSCRIPT_SECTION = "【新增对话记录】\n%s";

    private final LlmProviderRegistry llmProviderRegistry;

    private final LlmRole role;

    public LlmContextSummarizer(LlmProviderRegistry llmProviderRegistry, LlmRole role) {
        this.llmProviderRegistry = llmProviderRegistry;
        this.role = role;
    }

    @Override
    public Summary summarize(SummaryRequest request) {
        if (request == null || StringUtils.isBlank(request.transcript())) {
            return Summary.empty();
        }
        if (llmProviderRegistry == null || role == null || !llmProviderRegistry.available(role)) {
            log.debug("context summary skipped, role={}, reason=provider unavailable",
                    role == null ? null : role.getValue());
            return Summary.empty();
        }
        LlmProvider provider = llmProviderRegistry.get(role);
        if (provider == null || !provider.available()) {
            return Summary.empty();
        }
        String userPrompt = buildUserPrompt(request);
        try {
            LlmProvider.Completion completion = provider.completeWithUsage(SYSTEM_PROMPT, userPrompt);
            return new Summary(completion.text(), completion.usage());
        } catch (RuntimeException e) {
            // 摘要只是成本优化，失败时回退到裁剪，不中断正在进行的工作
            log.warn("context summary failed, role={}, reason={}", role.getValue(), e.getMessage());
            return Summary.empty();
        }
    }

    /**
     * 拼装摘要请求：上一份检查点单独成段，新增记录放在最后，方便模型区分增量与历史。
     */
    private String buildUserPrompt(SummaryRequest request) {
        StringBuilder builder = new StringBuilder(LENGTH_RULE.formatted(request.targetTokens()));
        if (request.hasPreviousSummary()) {
            builder.append(PREVIOUS_SECTION.formatted(request.previousSummary()));
        }
        builder.append(TRANSCRIPT_SECTION.formatted(request.transcript()));
        return builder.toString();
    }
}
