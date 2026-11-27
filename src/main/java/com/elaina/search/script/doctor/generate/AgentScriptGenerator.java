package com.elaina.search.script.doctor.generate;
import com.elaina.search.script.doctor.ScriptDoctorAgent;
import com.elaina.search.script.doctor.ScriptDoctorTools;

import java.util.List;
import java.util.stream.Collectors;

import com.elaina.search.ai.agent.AgentTraceListeners;
import com.elaina.search.ai.tools.ToolGuards;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.utils.text.ScriptContentExtractor;

import cn.hutool.core.util.StrUtil;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.ToolErrorHandlerResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于 LangChain4j AiServices 的脚本生成器（A4.1 §9.6）：带工具（侦察/自测）的生成 Agent
 * 模型来自 {@link LlmProviderRegistry} 的 DOCTOR 角色。面向所有 OpenAI 兼容 API（含推理模型）
 * 做健壮化：限制工具轮次、纠正幻觉工具名、工具参数/执行异常回灌给模型自我修复、空输出重试。
 *
 * @author elaina
 */
@Component
@Slf4j
public class AgentScriptGenerator implements ScriptGenerator {

    private final LlmProviderRegistry llmProviderRegistry;

    private final ScriptDoctorTools scriptDoctorTools;

    private final ScriptProperties scriptProperties;

    /**
     * 可用工具名清单（用于纠正模型幻觉工具名）
     */
    private final String availableTools;

    private volatile ScriptDoctorAgent agent;

    /**
     * 构建当前 agent 所用的模型引用：用于检测配置热更新后重建 agent（否则一直用旧模型）
     */
    private volatile ChatModel agentModel;

    public AgentScriptGenerator(LlmProviderRegistry llmProviderRegistry, ScriptDoctorTools scriptDoctorTools,
                                ScriptProperties scriptProperties) {
        this.llmProviderRegistry = llmProviderRegistry;
        this.scriptDoctorTools = scriptDoctorTools;
        this.scriptProperties = scriptProperties;
        this.availableTools = ToolSpecifications.toolSpecificationsFrom(scriptDoctorTools).stream()
                .map(ToolSpecification::name)
                .collect(Collectors.joining(", "));
    }

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.DOCTOR);
    }

    @Override
    public GeneratedScript generate(ScriptGenerationRequest request) {
        ThrowUtils.throwIf(!available(), ErrorCode.OPERATION_ERROR, "脚本生成模型不可用（请检查 atsume.llm/atsume.ai 配置）");
        long start = System.currentTimeMillis();
        String instruction = buildInstruction(request);
        String content = null;
        RuntimeException lastError = null;
        // 模型（尤其推理模型）偶发返回空内容、截断或工具调用参数非法：重试一次吸收瞬时抖动
        for (int attempt = 1; attempt <= 2 && StrUtil.isBlank(content); attempt++) {
            try {
                Result<String> result = agent().develop(attempt == 1 ? instruction
                        : instruction + "\n\n注意：上一次未产出可用脚本，请直接输出一个完整 ```js 代码块，不要调用工具。");
                String raw = result.content();
                content = ScriptContentExtractor.extract(raw);
                boolean truncated = result.finalResponse() != null
                        && FinishReason.LENGTH.equals(result.finalResponse().finishReason());
                if (StrUtil.isBlank(content) || truncated) {
                    log.warn("script generation blank/truncated, scriptName={}, attempt={}, rawLen={}, finishReason={}",
                            request.scriptName(), attempt, raw == null ? 0 : raw.length(),
                            result.finalResponse() == null ? null : result.finalResponse().finishReason());
                    if (truncated) {
                        // 半截脚本不能算成功：置空触发重试/失败
                        content = null;
                    }
                }
            } catch (RuntimeException e) {
                lastError = e;
                log.warn("script generation failed, scriptName={}, attempt={}, reason={}",
                        request.scriptName(), attempt, e.getMessage());
            }
        }
        String reason = lastError == null
                ? "模型未产出脚本内容（返回为空，请检查模型配置/额度）"
                : "模型调用失败: " + lastError.getMessage();
        ThrowUtils.throwIf(StrUtil.isBlank(content), ErrorCode.OPERATION_ERROR, reason);
        return new GeneratedScript(content, llmProviderRegistry.get(LlmRole.DOCTOR).modelName(),
                System.currentTimeMillis() - start);
    }

    private ScriptDoctorAgent agent() {
        ChatModel currentModel = llmProviderRegistry.getChatModel(LlmRole.DOCTOR);
        if (agent == null || currentModel != agentModel) {
            synchronized (this) {
                if (agent == null || currentModel != agentModel) {
                    AiServices<ScriptDoctorAgent> builder = AiServices.builder(ScriptDoctorAgent.class)
                            .chatModel(currentModel)
                            // 轮次上限：抓取失败时模型可能反复重试，限制轮次避免无限循环与 token 失控
                            .maxToolCallingRoundTrips(Math.max(scriptProperties.getDevMaxToolRounds(), 1))
                            // 幻觉工具名：不抛异常，回灌"可用工具清单"让模型自我纠正
                            .hallucinatedToolNameStrategy(request -> ToolExecutionResultMessage.from(request,
                                    "工具 '" + request.name() + "' 不存在。可用工具：" + availableTools
                                            + "。请改用正确工具，或直接输出完整脚本的 ```js 代码块。"))
                            // 工具参数 JSON 非法：回灌提示，避免整次生成因解析异常失败
                            .toolArgumentsErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                    "工具参数解析失败（" + safeMessage(error)
                                            + "）。请用合法 JSON 重新调用，或直接输出脚本。"))
                            // 工具执行异常：回灌提示，让模型换策略而非重复同一调用
                            .toolExecutionErrorHandler((error, context) -> ToolErrorHandlerResult.text(
                                    "工具执行失败（" + safeMessage(error)
                                            + "）。请调整参数或换用其他方式，不要重复同样的调用。"))
                            // 可观测性：每轮起止 + 工具调用带 invocationId
                            .registerListener(new AgentTraceListeners.Started())
                            .registerListener(new AgentTraceListeners.Completed())
                            .beforeToolExecution(exec -> log.info("script agent tool start, invocationId={}, tool={}",
                                    exec.invocationContext().invocationId(), exec.request().name()))
                            .afterToolExecution(exec -> log.info(
                                    "script agent tool done, invocationId={}, tool={}, resultLen={}",
                                    exec.invocationContext().invocationId(), exec.request().name(),
                                    exec.result() == null ? 0 : exec.result().length()));
                    // 无进展保护：同一轮内相同 (工具, 参数) 重复调用超过阈值即回灌提示
                    List<AiServiceTool> guardedTools = ToolGuards.withNoProgressGuard(List.of(scriptDoctorTools));
                    if (guardedTools != null) {
                        builder.tools(guardedTools);
                    } else {
                        builder.tools(scriptDoctorTools);
                    }
                    agent = builder.build();
                    agentModel = currentModel;
                }
            }
        }
        return agent;
    }

    private String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return StrUtil.maxLength(StrUtil.blankToDefault(message, error == null ? "未知错误" : error.getClass().getSimpleName()), 200);
    }

    /**
     * 组装生成指令：目标信息 + 上一轮脚本 + 失败反馈（强制逐条解决）
     */
    private String buildInstruction(ScriptGenerationRequest request) {
        StringBuilder builder = new StringBuilder();
        builder.append("目标脚本名: ").append(request.scriptName()).append("\n");
        builder.append("任务类型: ")
                .append(request.kind() == ScriptDevKindEnum.FIX ? "修复失效脚本" : "新建数据源").append("\n");
        builder.append("目标站点: ").append(StrUtil.blankToDefault(request.targetUrl(), "（未提供）")).append("\n");
        if (StrUtil.isNotBlank(request.requirement())) {
            builder.append("用户需求: ").append(request.requirement()).append("\n");
        }
        builder.append("\n分页要求（必读）：\n")
                .append("- 每页条数由调用方通过 opts.filters.pageSize 传入，偏移量必须按这个值计算，")
                .append("不能写死站点固定条数；\n")
                .append("- page 是页码，不是偏移量，常见错误是把 page 直接当 offset 导致第 2 页与第 1 页重复；\n")
                .append("- hasNext 必须诚实：确实还有下一页才返回 true，不能因为没看到总页数就判成末页；\n")
                .append("- 禁止用 Load more / 加载更多 / 下一页 / 次へ 等按钮文案判断分页；\n")
                .append("- 提交前调用 verifyPagination 检查第 1、2 页不重复、不缺条，")
                .append("验收还会用 20 和 12 两组每页条数复测。\n");
        if (StrUtil.isNotBlank(request.previousContent())) {
            builder.append("\n上一轮脚本（请在此基础上修订）:\n```js\n")
                    .append(request.previousContent()).append("\n```\n");
        }
        if (request.feedback() != null && !request.feedback().isEmpty()) {
            builder.append("\n上一轮未通过原因（必须逐条解决）:\n");
            request.feedback().forEach(item -> builder.append("- ").append(item).append("\n"));
        }
        builder.append("\n请按工作方式执行，最终只输出完整脚本的 ```js 代码块。");
        return builder.toString();
    }
}
