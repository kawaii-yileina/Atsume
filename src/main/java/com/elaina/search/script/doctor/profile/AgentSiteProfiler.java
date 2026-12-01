package com.elaina.search.script.doctor.profile;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.elaina.search.ai.agent.AgentPrompts;
import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.ToolResultPolicy;
import com.elaina.search.ai.runtime.context.compaction.ContextCompactor;
import com.elaina.search.ai.runtime.context.compaction.LlmContextSummarizer;
import com.elaina.search.ai.runtime.context.compaction.SummarizingContextCompactor;
import com.elaina.search.ai.runtime.loop.AgentLoop;
import com.elaina.search.ai.runtime.loop.AgentLoopListener;
import com.elaina.search.ai.runtime.loop.AgentLoopRequest;
import com.elaina.search.ai.runtime.loop.AgentLoopResult;
import com.elaina.search.ai.runtime.loop.AgentTool;
import com.elaina.search.ai.runtime.loop.AgentTools;
import com.elaina.search.ai.runtime.spill.SpillReadTool;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.script.doctor.ScriptDoctorTools;
import com.elaina.search.script.doctor.ScriptToolNames;
import com.elaina.search.script.doctor.generate.ScriptSandbox;
import com.elaina.search.script.doctor.probe.ScriptProbeFetchTools;
import com.elaina.search.script.doctor.probe.SourceBlockCheck;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.input.PromptTemplate;
import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于受限工具循环的站点探查器。
 *
 * 分两步：先让探查 Agent 只使用观察类工具获取站点事实，再用一次摘要调用把记录收敛成
 * {@link SiteProfile}。生成阶段只读画像，原始页面不会进入生成上下文。
 *
 * 探查和摘要共用任务 token 预算；任何一步超限都直接抛出，由生成器统一翻译成任务失败。
 *
 * @author elaina
 */
@Component
@Slf4j
public class AgentSiteProfiler implements SiteProfiler {

    /**
     * 探查阶段允许调用的工具；试跑和分页工具只在正式验证步骤使用，避免探查阶段消耗源站请求。
     */
    private static final Set<String> PROBE_TOOL_NAMES = Set.of(
            ScriptToolNames.LIST_SKILLS,
            ScriptToolNames.READ_SKILL,
            ScriptToolNames.INSPECT_PAGE,
            ScriptToolNames.RENDER_PAGE,
            ScriptToolNames.FETCH_PAGE,
            ScriptToolNames.FETCH_JSON,
            ScriptToolNames.POST_JSON,
            ScriptToolNames.LIST_SCRIPT_CATALOG,
            ScriptToolNames.READ_SCRIPT,
            ScriptToolNames.READ_SCRIPT_RANGE,
            ScriptToolNames.GET_LATEST_FEEDBACK,
            SpillReadTool.TOOL_NAME);

    private static final String PROBE_FINALIZE_INSTRUCTION =
            "探查轮次已用完。请直接输出已确认的探查记录，不要再请求任何工具。";

    /**
     * 摘要输出不合法时最多尝试两次：第二次改用更严格的单行 JSON 提示词。
     */
    private static final int MAX_PROFILE_ATTEMPTS = 2;

    private final LlmProviderRegistry llmProviderRegistry;

    private final ScriptProperties properties;

    private final AgentLoop agentLoop;

    private final ToolResultPolicy toolResultPolicy;

    private final ScriptDoctorTools scriptDoctorTools;

    private final SpillReadTool spillReadTool;

    private final ContextCompactor contextCompactor;

    private final ScriptSandbox scriptSandbox;

    public AgentSiteProfiler(LlmProviderRegistry llmProviderRegistry, ScriptProperties properties,
                             AgentLoop agentLoop, ToolResultPolicy toolResultPolicy,
                             ScriptDoctorTools scriptDoctorTools, SpillReadTool spillReadTool,
                             ScriptSandbox scriptSandbox) {
        this.llmProviderRegistry = llmProviderRegistry;
        this.properties = properties;
        this.agentLoop = agentLoop;
        this.toolResultPolicy = toolResultPolicy;
        this.scriptDoctorTools = scriptDoctorTools;
        this.spillReadTool = spillReadTool;
        this.scriptSandbox = scriptSandbox;
        // 探查上下文超限时把较早轮次压成摘要，模型仍记得已查过哪些页面
        this.contextCompactor = new SummarizingContextCompactor(
                new LlmContextSummarizer(llmProviderRegistry, LlmRole.DOCTOR),
                new CharRatioTokenEstimator());
    }

    /**
     * 组装本次探查的工具：抓取工具按任务 id 新建，其余工具无状态、可共享。
     */
    private List<AgentTool> probeTools(long taskId) {
        return AgentTools.select(
                AgentTools.from(List.of(scriptDoctorTools, spillReadTool,
                        new ScriptProbeFetchTools(scriptSandbox, taskId))),
                PROBE_TOOL_NAMES);
    }

    @Override
    public SiteProfilingResult profile(SiteProbeRequest request, TaskTokenBudget budget) {
        if (!llmProviderRegistry.available(LlmRole.DOCTOR)) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "脚本生成模型不可用（请检查 atsume.llm/atsume.ai 配置）");
        }
        ChatModel model = llmProviderRegistry.getChatModel(LlmRole.DOCTOR);
        TaskTokenBudget effectiveBudget = budget == null
                ? new TaskTokenBudget(TaskTokenBudget.UNLIMITED) : budget;
        long startedAt = System.currentTimeMillis();

        AgentLoopResult probeResult = agentLoop.run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(
                        SystemMessage.from(renderProbePrompt()),
                        UserMessage.from(buildProbeInstruction(request))))
                .tools(probeTools(request.taskId()))
                .maxToolSteps(Math.max(properties.getDevProbeMaxToolRounds(), 1))
                .contextMaxTokens(properties.getDevContextMaxTokens())
                .contextMaxTurns(properties.getDevContextMaxTurns())
                .retainRecentToolResults(properties.getDevRetainRecentToolResults())
                .compactor(contextCompactor)
                .toolResultPolicy(toolResultPolicy)
                .spillScope(String.valueOf(request.taskId()))
                .budget(effectiveBudget)
                .finalizationInstruction(PROBE_FINALIZE_INSTRUCTION)
                .listener(listener(request.taskId()))
                .build());

        String notes = StringUtils.trimToEmpty(probeResult.content());
        if (StringUtils.isBlank(notes)) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "站点探查没有得到可用结论（停止原因：" + probeResult.stopReason() + "）");
        }
        // 站点整体不可用时不必再花一次摘要调用，直接按源站不可用失败
        SourceBlockCheck.throwIfBlocked(scriptSandbox.probeObservation(request.taskId()),
                request.taskId());

        ProfileSummary summary = summarize(request, notes, effectiveBudget);
        SiteProfile profile = summary.profile();
        ModelUsage usage = probeResult.usage().plus(summary.usage());
        log.info("site profile ready, taskId={}, site={}, probeCalls={}, summaryCalls={}, usage={}, elapsedMs={}",
                request.taskId(), profile.siteName(), probeResult.modelCalls(), summary.modelCalls(),
                usage, System.currentTimeMillis() - startedAt);
        return new SiteProfilingResult(profile, usage,
                probeResult.modelCalls() + summary.modelCalls());
    }

    /**
     * 渲染探查系统提示词；预算数字来自配置和沙箱上限，避免提示词与运行时限制漂移。
     */
    private String renderProbePrompt() {
        String budgetRules = AgentPrompts.probeBudgetRules(
                Math.max(properties.getDevProbeMaxToolRounds(), 1),
                Math.max(properties.getDevExploreMaxCalls(), 1));
        return PromptTemplate.from(AgentPrompts.SITE_PROBE)
                .apply(Map.<String, Object>of("probeBudgetRules", budgetRules))
                .text();
    }

    private String buildProbeInstruction(SiteProbeRequest request) {
        StringBuilder builder = new StringBuilder();
        builder.append("目标脚本名: ").append(StringUtils.defaultIfBlank(request.scriptName(), "（未提供）"))
                .append('\n');
        builder.append("任务类型: ")
                .append(request.kind() == ScriptDevKindEnum.FIX ? "修复失效脚本" : "新建数据源")
                .append('\n');
        builder.append("目标站点: ")
                .append(StringUtils.defaultIfBlank(request.targetUrl(), "（未提供）"))
                .append('\n');
        if (StringUtils.isNotBlank(request.requirement())) {
            builder.append("用户需求: ").append(request.requirement()).append('\n');
        }
        builder.append("\n请开始探查，最后按字段输出事实。");
        return builder.toString();
    }

    /**
     * 把探查记录压缩成结构化画像；输出不合法时重试一次，仍失败则终止，不返回半成品。
     */
    private ProfileSummary summarize(SiteProbeRequest request, String notes, TaskTokenBudget budget) {
        LlmProvider provider = llmProviderRegistry.get(LlmRole.DOCTOR);
        if (provider == null || !provider.available()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "脚本生成模型不可用，无法生成站点画像");
        }
        String input = "目标站点："
                + StringUtils.defaultIfBlank(request.targetUrl(), SiteProfile.UNCONFIRMED)
                + "\n用户需求："
                + StringUtils.defaultIfBlank(request.requirement(), SiteProfile.UNCONFIRMED)
                + "\n探查记录：\n"
                + StringUtils.abbreviate(notes, Math.max(properties.getDevSiteProfileInputChars(), 200));

        ModelUsage usage = ModelUsage.EMPTY;
        int modelCalls = 0;
        String lastFailure = "";
        for (int attempt = 1; attempt <= MAX_PROFILE_ATTEMPTS; attempt++) {
            // 重试仍必须带上完整字段定义；只写「字段与之前相同」会让模型自己发明字段名
            String systemPrompt = attempt == 1
                    ? AgentPrompts.SITE_PROFILE
                    : AgentPrompts.SITE_PROFILE + "\n\n" + AgentPrompts.SITE_PROFILE_RETRY;
            String attemptInput = attempt == 1 ? input : input
                    + "\n\n上一次输出无法解析，原因：" + lastFailure + "\n请严格按上述字段重新输出。";
            LlmProvider.Completion completion = provider.completeWithUsage(systemPrompt, attemptInput);
            budget.consume(completion.usage());
            usage = usage.plus(completion.usage());
            modelCalls++;
            try {
                return new ProfileSummary(SiteProfileParser.parse(completion.text()), usage, modelCalls);
            } catch (IllegalArgumentException e) {
                lastFailure = e.getMessage();
                log.warn("site profile output invalid, taskId={}, attempt={}, reason={}",
                        request.taskId(), attempt, e.getMessage());
            }
        }
        throw new BusinessException(ErrorCode.OPERATION_ERROR,
                "站点画像生成失败：模型连续两次没有输出合法 JSON");
    }

    /**
     * 观测点：探查阶段的模型调用、工具结果和上下文压缩都记日志，便于按任务核算成本。
     */
    private AgentLoopListener listener(long taskId) {
        return new AgentLoopListener() {
            @Override
            public void onModelCall(int callIndex, ModelUsage usage) {
                log.info("site probe model call, taskId={}, call={}, input={}, output={}, total={}, cacheRead={}",
                        taskId, callIndex, usage.inputTokens(), usage.outputTokens(),
                        usage.totalTokens(), usage.cacheReadTokens());
            }

            @Override
            public void onCompacted(int beforeTokens, int afterTokens) {
                log.info("site probe context compacted, taskId={}, before={}, after={}",
                        taskId, beforeTokens, afterTokens);
            }

            @Override
            public void onToolResult(int step, String toolName, int rawChars, boolean truncated) {
                log.info("site probe tool result, taskId={}, step={}, tool={}, chars={}, truncated={}",
                        taskId, step, toolName, rawChars, truncated);
            }
        };
    }

    /**
     * 画像摘要的中间结果，携带本次摘要累计用量。
     */
    private record ProfileSummary(SiteProfile profile, ModelUsage usage, int modelCalls) {
    }
}
