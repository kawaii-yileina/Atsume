package com.elaina.search.script.doctor.generate;

import java.util.List;
import java.util.Map;

import com.elaina.search.ai.agent.AgentPrompts;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.runtime.loop.AgentLoop;
import com.elaina.search.ai.runtime.loop.AgentLoopListener;
import com.elaina.search.ai.runtime.loop.AgentLoopRequest;
import com.elaina.search.ai.runtime.loop.AgentLoopResult;
import com.elaina.search.ai.runtime.loop.AgentStopReason;
import com.elaina.search.ai.runtime.edit.EditApplyResult;
import com.elaina.search.ai.runtime.edit.EditBlockApplier;
import com.elaina.search.ai.runtime.edit.EditBlockParser;
import com.elaina.search.ai.runtime.spill.SpillStore;
import com.elaina.search.ai.runtime.usage.ModelUsage;
import com.elaina.search.ai.runtime.usage.TaskTokenBudget;
import com.elaina.search.ai.runtime.usage.TaskTokenBudgetRegistry;
import com.elaina.search.ai.runtime.usage.TokenBudgetExceededException;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.script.analyze.ScriptLanguageGuide;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.script.doctor.probe.SourceBlockCheck;
import com.elaina.search.script.doctor.profile.SiteProbeRequest;
import com.elaina.search.script.doctor.profile.SiteProfile;
import com.elaina.search.script.doctor.profile.SiteProfiler;
import com.elaina.search.script.doctor.profile.SiteProfilingResult;
import com.elaina.search.script.skill.SkillProvider;
import com.elaina.search.script.test.pagination.ScriptPaginationVerifier;
import com.elaina.search.utils.text.ScriptContentExtractor;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.model.output.FinishReason;
import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 两阶段脚本生成器：先探查站点得到画像，再在不带工具的单轮里写完整脚本。
 *
 * 生成阶段只接收站点画像、脚本契约和上一轮失败反馈，原始 HTML 不再进入上下文；
 * 探查和生成共用任务 token 预算，输出被长度截断或为空时明确失败。
 * 修复轮让模型提交内联编辑块而不是重写整篇脚本，编辑无法应用时自动回退到整篇重写。
 * 工具循环的成本控制（压缩、截断、落盘、收尾）由可复用的 {@link AgentLoop} 负责。
 *
 * @author elaina
 */
@Component
@Slf4j
public class AgentScriptGenerator implements ScriptGenerator {

    /**
     * 分页要求与验收参数由流水线固定，写进生成指令避免模型猜分页语义。
     */
    private static final String PAGINATION_RULES = """
            分页要求（必读）：
            - 每页条数由调用方通过 opts.filters.pageSize 传入，偏移量必须按这个值计算，不能写死站点固定条数；
            - page 是页码，不是偏移量，常见错误是把 page 直接当 offset 导致第 2 页与第 1 页重复；
            - hasNext 必须诚实：确实还有下一页才返回 true，不能因为没看到总页数就判成末页；
            - 禁止用 Load more / 加载更多 / 下一页 / 次へ 等按钮文案判断分页；
            - 验收会用 %d 和 %d 两组每页条数复测第 1、2 页，必须不重复、不缺条。
            """.formatted(ScriptPaginationVerifier.VERIFICATION_PAGE_SIZES.get(0),
            ScriptPaginationVerifier.VERIFICATION_PAGE_SIZES.get(1));

    private static final String CONTRACT_MISSING =
            "（契约文档未加载，严格按脚本语法规则和站点画像编写，不要臆造宿主 API）";

    /**
     * 失败反馈单条最大字符数；失败原文可能夹带上百行日志，全量塞回会浪费上下文。
     */
    private static final int FEEDBACK_ITEM_MAX_CHARS = 1_000;

    /**
     * 失败反馈合计最大字符数；超出后只保留前面的条目并注明省略。
     */
    private static final int FEEDBACK_TOTAL_MAX_CHARS = 2_000;

    /**
     * 脚本入口函数签名；用于识别模型是否无视编辑要求、直接输出了整篇脚本。
     */
    private static final String ENTRY_FUNCTION_SIGNATURE = "function search(";

    private final LlmProviderRegistry llmProviderRegistry;

    private final ScriptProperties scriptProperties;

    private final ScriptSandbox scriptSandbox;

    private final AgentLoop agentLoop;

    private final TaskTokenBudgetRegistry tokenBudgetRegistry;

    private final SpillStore spillStore;

    private final SiteProfiler siteProfiler;

    private final SkillProvider skillProvider;

    public AgentScriptGenerator(LlmProviderRegistry llmProviderRegistry, ScriptProperties scriptProperties,
                                ScriptSandbox scriptSandbox, AgentLoop agentLoop,
                                TaskTokenBudgetRegistry tokenBudgetRegistry, SpillStore spillStore,
                                SiteProfiler siteProfiler, SkillProvider skillProvider) {
        this.llmProviderRegistry = llmProviderRegistry;
        this.scriptProperties = scriptProperties;
        this.scriptSandbox = scriptSandbox;
        this.agentLoop = agentLoop;
        this.tokenBudgetRegistry = tokenBudgetRegistry;
        this.spillStore = spillStore;
        this.siteProfiler = siteProfiler;
        this.skillProvider = skillProvider;
    }

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.DOCTOR);
    }

    @Override
    public GeneratedScript generate(ScriptGenerationRequest request) {
        ThrowUtils.throwIf(!available(), ErrorCode.OPERATION_ERROR,
                "脚本生成模型不可用（请检查 atsume.llm/atsume.ai 配置）");
        long taskId = request.taskId();
        // 每次生成使用新的探查熔断器和抓取预算，避免上一次探索影响本次
        scriptSandbox.beginSession(taskId);
        // 上一轮落盘的工具结果不会再被本轮模型引用，先清掉，避免旧路径和磁盘占用累积
        spillStore.clearScope(String.valueOf(taskId));
        long start = System.currentTimeMillis();
        ChatModel model = llmProviderRegistry.getChatModel(LlmRole.DOCTOR);
        TaskTokenBudget budget = tokenBudgetRegistry.current(taskId);
        try {
            return generateWithSession(request, model, budget, start);
        } finally {
            // 会话状态按任务隔离，任务结束后必须释放，避免并发任务互相看到对方的统计
            scriptSandbox.endSession(taskId);
        }
    }

    /**
     * 在任务会话内执行探查与生成；任务 id、预算和模型已由入口准备好。
     */
    private GeneratedScript generateWithSession(ScriptGenerationRequest request, ChatModel model,
                                                TaskTokenBudget budget, long start) {
        try {
            ModelUsage usage = ModelUsage.EMPTY;
            int modelCalls = 0;
            SiteProfile profile = request.siteProfile();
            // 站点画像在一个任务内只探查一次；后续修复轮次直接复用，避免重复抓页面
            if (profile == null) {
                SiteProfilingResult profiling = siteProfiler.profile(new SiteProbeRequest(
                        request.scriptName(), request.kind(), request.targetUrl(),
                        request.requirement(), request.taskId()), budget);
                profile = profiling.profile();
                usage = usage.plus(profiling.usage());
                modelCalls += profiling.modelCalls();
                failIfSourceBlocked(request.taskId());
            }
            GenerationOutcome outcome = writeScript(model, request, profile, budget);
            return buildGeneratedScript(request, profile, outcome, usage, modelCalls, start);
        } catch (BusinessException e) {
            throw e;
        } catch (TokenBudgetExceededException e) {
            log.warn("script generation token budget exceeded, taskId={}, used={}, limit={}",
                    request.taskId(), e.usedTokens(), e.limitTokens());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, e.getMessage());
        } catch (RuntimeException e) {
            log.warn("script generation failed, taskId={}, scriptName={}, reason={}",
                    request.taskId(), request.scriptName(), e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, ScriptGenerationFailures.describe(e));
        }
    }

    /**
     * 探查阶段一次都没抓成功、失败又全是源站级错误时直接终止。
     *
     * 此时站点整体不可用，继续生成脚本必然在沙箱实测环节失败，只会白耗一次模型调用。
     */
    private void failIfSourceBlocked(long taskId) {
        SourceBlockCheck.throwIfBlocked(scriptSandbox.probeObservation(taskId), taskId);
    }

    /**
     * 校验模型输出并组装结果；输出被长度截断或没有脚本内容时不能当成可用结果。
     */
    private GeneratedScript buildGeneratedScript(ScriptGenerationRequest request, SiteProfile profile,
                                                 GenerationOutcome outcome, ModelUsage usage,
                                                 int modelCalls, long startedAt) {
        if (FinishReason.LENGTH.equals(outcome.finishReason())) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "模型输出达到长度上限被截断，请重试；如果反复出现，请缩小脚本范围");
        }
        String content = outcome.content();
        if (StringUtils.isBlank(content)) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR,
                    "模型未产出脚本内容（停止原因：" + outcome.stopReason()
                            + "，模型调用 " + (modelCalls + outcome.modelCalls()) + " 次）");
        }
        ModelUsage totalUsage = usage.plus(outcome.usage());
        int totalCalls = modelCalls + outcome.modelCalls();
        log.info("script generation completed, taskId={}, scriptName={}, stopReason={}, finishReason={}, modelCalls={}, usage={}",
                request.taskId(), request.scriptName(), outcome.stopReason(), outcome.finishReason(),
                totalCalls, totalUsage);
        return new GeneratedScript(content, llmProviderRegistry.get(LlmRole.DOCTOR).modelName(),
                System.currentTimeMillis() - startedAt, totalUsage, profile);
    }

    /**
     * 写入脚本：有上一版和失败反馈时先尝试内联编辑，编辑无法应用时回退整篇重写。
     *
     * 回退只发生在锚点抄错、输出被截断这类异常情况下，并复用同一份上下文和预算；
     * 正常情况下修复轮只输出改动片段，省掉重复输出整篇脚本的开销。
     */
    private GenerationOutcome writeScript(ChatModel model, ScriptGenerationRequest request,
                                          SiteProfile profile, TaskTokenBudget budget) {
        if (!shouldEditScript(request)) {
            AgentLoopResult result = runScriptModel(model, request, profile, budget, false, null);
            return GenerationOutcome.of(ScriptContentExtractor.extract(result.content()), result);
        }
        AgentLoopResult editResult = runScriptModel(model, request, profile, budget, true, null);
        EditApplyResult applied = applyEdits(request.previousContent(), editResult);
        if (applied.success()) {
            if (applied.appliedCount() > 0) {
                log.info("script diff edit applied, taskId={}, blocks={}",
                        request.taskId(), applied.appliedCount());
            } else {
                log.info("script model returned full script instead of edits, taskId={}",
                        request.taskId());
            }
            return GenerationOutcome.of(applied.content(), editResult);
        }
        log.warn("script diff edit not applied, falling back to full rewrite, taskId={}, reason={}",
                request.taskId(), applied.failureReason());
        String note = "\n上一次提交的编辑没有成功应用（" + applied.failureReason()
                + "），请直接输出完整脚本。";
        AgentLoopResult rewrite = runScriptModel(model, request, profile, budget, false, note);
        return GenerationOutcome.of(ScriptContentExtractor.extract(rewrite.content()), rewrite)
                .mergedWith(editResult);
    }

    /**
     * 只有存在上一版脚本和失败反馈时才走差分编辑；首轮生成没有可修订的底稿。
     */
    private boolean shouldEditScript(ScriptGenerationRequest request) {
        return scriptProperties.isDevDiffEditEnabled()
                && StringUtils.isNotBlank(request.previousContent())
                && request.feedback() != null && !request.feedback().isEmpty();
    }

    /**
     * 解析模型提交的编辑块并应用到上一版脚本。
     *
     * 输出被长度截断、或存在未闭合的编辑块时，不做部分应用：
     * 只应用前半段会产出半新半旧、难以排查的脚本。
     * 模型无视编辑要求直接给出整篇脚本时直接采用，避免多花一次调用。
     */
    private EditApplyResult applyEdits(String previousContent, AgentLoopResult result) {
        if (FinishReason.LENGTH.equals(result.finishReason())) {
            return EditApplyResult.failed(previousContent, 0, "模型输出达到长度上限被截断");
        }
        EditBlockParser.ParseResult parsed = EditBlockParser.parse(result.content());
        if (parsed.incomplete()) {
            return EditApplyResult.failed(previousContent, 0, "编辑块不完整，输出可能被截断");
        }
        if (!parsed.blocks().isEmpty()) {
            return EditBlockApplier.apply(previousContent, parsed.blocks());
        }
        String fullScript = ScriptContentExtractor.extract(result.content());
        if (looksLikeCompleteScript(fullScript)) {
            return EditApplyResult.fullScript(fullScript);
        }
        return EditApplyResult.failed(previousContent, 0, "输出中没有找到编辑块");
    }

    /**
     * 是否是一份完整脚本：元数据头和 search 入口都在，说明模型写了整篇而不是片段。
     *
     * 只用来避免把一段说明或半个函数误当成完整脚本，条件比对宽松更安全。
     */
    private boolean looksLikeCompleteScript(String content) {
        return StringUtils.isNotBlank(content)
                && content.contains(ScriptMetaParser.TAG)
                && content.contains(ENTRY_FUNCTION_SIGNATURE);
    }

    /**
     * 调用一次不带工具的生成请求；修复轮与整篇重写共用同一套上下文和预算。
     */
    private AgentLoopResult runScriptModel(ChatModel model, ScriptGenerationRequest request,
                                           SiteProfile profile, TaskTokenBudget budget,
                                           boolean editMode, String extraInstruction) {
        return agentLoop.run(AgentLoopRequest.builder()
                .chatModel(model)
                .initialMessages(List.of(
                        SystemMessage.from(renderSystemPrompt(editMode)),
                        UserMessage.from(buildInstruction(request, profile, editMode, extraInstruction))))
                .tools(List.of())
                .contextMaxTokens(scriptProperties.getDevContextMaxTokens())
                .contextMaxTurns(scriptProperties.getDevContextMaxTurns())
                .retainRecentToolResults(scriptProperties.getDevRetainRecentToolResults())
                .budget(budget)
                .listener(listener(request.taskId()))
                .build());
    }

    /**
     * 渲染系统提示词：语法规则、脚本契约和输出要求由运行时注入，避免提示词写死后与实际限制漂移。
     */
    private String renderSystemPrompt(boolean editMode) {
        String contract = skillProvider.get(AgentPrompts.CONTRACT_SKILL_NAME)
                .map(skill -> StringUtils.abbreviate(skill.content(),
                        Math.max(scriptProperties.getDevSkillTextLimit(), 200)))
                .orElse(CONTRACT_MISSING);
        return PromptTemplate.from(AgentPrompts.SCRIPT_DOCTOR)
                .apply(Map.<String, Object>of(
                        "scriptSyntaxRules", ScriptLanguageGuide.promptGuidance(),
                        "scriptContract", contract,
                        "scriptOutputRules", editMode
                                ? AgentPrompts.SCRIPT_OUTPUT_EDIT : AgentPrompts.SCRIPT_OUTPUT_FULL))
                .text();
    }

    /**
     * 组装生成指令：目标信息 + 站点画像 + 分页契约 + 上一版脚本与失败反馈。
     */
    private String buildInstruction(ScriptGenerationRequest request, SiteProfile profile,
                                    boolean editMode, String extraInstruction) {
        StringBuilder builder = new StringBuilder();
        builder.append("目标脚本名: ").append(StringUtils.defaultIfBlank(request.scriptName(), "（未提供）"))
                .append('\n');
        builder.append("任务类型: ")
                .append(request.kind() == ScriptDevKindEnum.FIX ? "修复失效脚本" : "新建数据源").append('\n');
        builder.append("目标站点: ")
                .append(StringUtils.defaultIfBlank(request.targetUrl(), "（未提供）")).append('\n');
        if (StringUtils.isNotBlank(request.requirement())) {
            builder.append("用户需求: ").append(request.requirement()).append('\n');
        }
        builder.append('\n').append(profile.toPromptText(scriptProperties.getDevSiteProfileMaxChars()))
                .append('\n');
        builder.append('\n').append(PAGINATION_RULES);
        if (StringUtils.isNotBlank(request.previousContent())) {
            builder.append("\n上一轮脚本（请在此基础上修订）:\n```js\n")
                    .append(request.previousContent()).append("\n```\n");
        }
        if (request.feedback() != null && !request.feedback().isEmpty()) {
            builder.append("\n上一轮未通过原因（必须逐条解决）:\n");
            appendFeedback(builder, request.feedback());
        }
        if (editMode) {
            builder.append("\n按失败原因定位到具体函数或代码片段，只提交编辑块，不要改动未提到的部分。");
        }
        if (StringUtils.isNotBlank(extraInstruction)) {
            builder.append(extraInstruction);
        }
        builder.append(editMode
                ? "\n请按输出要求提交编辑块。"
                : "\n请直接输出完整脚本的 ```js 代码块。");
        return builder.toString();
    }

    /**
     * 追加失败反馈：单条与合计都有长度上限，避免把整段日志原样塞回模型。
     *
     * 截断只发生在异常长的反馈上；正常失败原因很短，不受影响。
     */
    private void appendFeedback(StringBuilder builder, List<String> feedback) {
        int remaining = FEEDBACK_TOTAL_MAX_CHARS;
        for (String item : feedback) {
            if (StringUtils.isBlank(item)) {
                continue;
            }
            if (remaining <= 0) {
                builder.append("- （其余反馈已省略）\n");
                return;
            }
            String text = StringUtils.abbreviate(item.strip(), FEEDBACK_ITEM_MAX_CHARS);
            if (text.length() > remaining) {
                // abbreviate 至少需要 4 个字符才能补省略号，剩余不足时直接标注省略
                if (remaining < 4) {
                    builder.append("- （其余反馈已省略）\n");
                    return;
                }
                text = StringUtils.abbreviate(text, remaining);
            }
            builder.append("- ").append(text).append('\n');
            remaining -= text.length();
        }
    }

    /**
     * 观测点：把每次模型调用和上下文压缩写进日志，便于按任务核算成本。
     */
    private AgentLoopListener listener(long taskId) {
        return new AgentLoopListener() {
            @Override
            public void onModelCall(int callIndex, ModelUsage usage) {
                log.info("script agent model call, taskId={}, call={}, input={}, output={}, total={}, cacheRead={}",
                        taskId, callIndex, usage.inputTokens(), usage.outputTokens(),
                        usage.totalTokens(), usage.cacheReadTokens());
            }

            @Override
            public void onCompacted(int beforeTokens, int afterTokens) {
                log.info("script agent context compacted, taskId={}, before={}, after={}",
                        taskId, beforeTokens, afterTokens);
            }

            @Override
            public void onToolResult(int step, String toolName, int rawChars, boolean truncated) {
                log.info("script agent tool result, taskId={}, step={}, tool={}, chars={}, truncated={}",
                        taskId, step, toolName, rawChars, truncated);
            }
        };
    }

    /**
     * 一次生成（可能包含编辑失败后的整篇重写）的产物：最终脚本正文、用量、调用次数和停止原因。
     */
    private record GenerationOutcome(String content, ModelUsage usage, int modelCalls,
                                     FinishReason finishReason, AgentStopReason stopReason) {

        static GenerationOutcome of(String content, AgentLoopResult result) {
            return new GenerationOutcome(content, result.usage(), result.modelCalls(),
                    result.finishReason(), result.stopReason());
        }

        /**
         * 把编辑阶段的用量与调用次数并入最终结果，正文保持整篇重写的内容。
         */
        GenerationOutcome mergedWith(AgentLoopResult editResult) {
            return new GenerationOutcome(content, usage.plus(editResult.usage()),
                    modelCalls + editResult.modelCalls(), finishReason, stopReason);
        }
    }
}
