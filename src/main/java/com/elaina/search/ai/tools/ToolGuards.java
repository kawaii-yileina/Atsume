package com.elaina.search.ai.tools;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.invocation.InvocationParameters;
import dev.langchain4j.service.tool.AiServiceTool;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import dev.langchain4j.service.tool.ToolExecutionResult;
import dev.langchain4j.service.tool.ToolExecutor;
import lombok.extern.slf4j.Slf4j;

/**
 * 工具无进展保护（P1，InkOS no-progress guard 思路）：
 * 同一轮对话内，若同一工具用相同参数被重复调用超过阈值，直接回灌"请勿重复调用"的提示，
 * 阻止模型在工具失败/无结果时无限空转、烧 token。
 * 计数存放在每次调用独立的 {@link InvocationParameters} 中，天然按轮隔离，线程安全。
 *
 * @author elaina
 */
@Slf4j
public final class ToolGuards {

    /**
     * 单轮内同一 (工具, 参数) 允许的最大重复次数
     */
    public static final int DEFAULT_MAX_REPEATS = 3;

    private static final String COUNTER_KEY = "atsume.noProgress.toolCalls";

    private ToolGuards() {
    }

    /**
     * 为一组工具对象构建带无进展保护的 {@link AiServiceTool} 列表；
     * 若任一工具方法无法解析（如被代理包装），返回 null 交由调用方回退为原始注册，避免丢工具。
     */
    public static List<AiServiceTool> withNoProgressGuard(List<Object> toolObjects) {
        return withNoProgressGuard(toolObjects, DEFAULT_MAX_REPEATS);
    }

    public static List<AiServiceTool> withNoProgressGuard(List<Object> toolObjects, int maxRepeats) {
        List<AiServiceTool> tools = new ArrayList<>();
        for (Object toolObject : toolObjects) {
            for (ToolSpecification spec : ToolSpecifications.toolSpecificationsFrom(toolObject)) {
                Method method = findMethod(toolObject, spec.name());
                if (method == null) {
                    log.warn("tool method not resolved for no-progress guard, fallback to raw tools, tool={}",
                            spec.name());
                    return null;
                }
                ToolExecutor delegate = new DefaultToolExecutor(toolObject, method);
                tools.add(AiServiceTool.builder()
                        .toolSpecification(spec)
                        .toolExecutor(new NoProgressToolExecutor(delegate, Math.max(maxRepeats, 1)))
                        .build());
            }
        }
        return tools;
    }

    private static Method findMethod(Object toolObject, String toolName) {
        for (Method method : toolObject.getClass().getMethods()) {
            Tool annotation = method.getAnnotation(Tool.class);
            if (annotation == null) {
                continue;
            }
            String name = annotation.name() == null || annotation.name().isBlank()
                    ? method.getName() : annotation.name();
            if (name.equals(toolName)) {
                return method;
            }
        }
        return null;
    }

    /**
     * 计数型工具执行器：超过阈值不再真正执行，直接回灌提示
     */
    private static final class NoProgressToolExecutor implements ToolExecutor {

        private final ToolExecutor delegate;

        private final int maxRepeats;

        NoProgressToolExecutor(ToolExecutor delegate, int maxRepeats) {
            this.delegate = delegate;
            this.maxRepeats = maxRepeats;
        }

        @Override
        public String execute(ToolExecutionRequest request, Object memoryId) {
            return delegate.execute(request, memoryId);
        }

        @Override
        @SuppressWarnings("unchecked")
        public ToolExecutionResult executeWithContext(ToolExecutionRequest request, InvocationContext context) {
            InvocationParameters parameters = context.invocationParameters();
            Map<String, Integer> counts = parameters.get(COUNTER_KEY);
            if (counts == null) {
                counts = new ConcurrentHashMap<>();
                parameters.put(COUNTER_KEY, counts);
            }
            String key = request.name() + "|" + (request.arguments() == null ? "" : request.arguments());
            int count = counts.merge(key, 1, Integer::sum);
            if (count > maxRepeats) {
                return ToolExecutionResult.builder()
                        .isError(true)
                        .resultText("检测到重复调用：同一工具相同参数已调用 " + maxRepeats
                                + " 次仍未取得进展。请停止重复调用，基于已有结果直接给出结论，或换用其他工具/参数。")
                        .build();
            }
            return delegate.executeWithContext(request, context);
        }
    }
}
