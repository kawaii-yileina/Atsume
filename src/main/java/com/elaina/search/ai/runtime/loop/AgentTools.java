package com.elaina.search.ai.runtime.loop;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import dev.langchain4j.service.tool.ToolExecutor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.util.CollectionUtils;

/**
 * 把带 {@link Tool} 注解的普通对象转换成 Agent 循环可用的工具列表。
 *
 * 复用 LangChain4j 的声明解析和参数绑定，不自己实现 JSON 参数转换。
 *
 * @author elaina
 */
public final class AgentTools {

    private AgentTools() {
    }

    /**
     * 构建工具列表；任何一个方法无法解析都直接失败，避免工具在运行期静默消失。
     */
    public static List<AgentTool> from(List<Object> toolObjects) {
        if (CollectionUtils.isEmpty(toolObjects)) {
            return List.of();
        }
        List<AgentTool> tools = new ArrayList<>();
        for (Object toolObject : toolObjects) {
            if (toolObject == null) {
                continue;
            }
            for (ToolSpecification specification : ToolSpecifications.toolSpecificationsFrom(toolObject)) {
                Method method = findMethod(toolObject, specification.name());
                if (method == null) {
                    throw new IllegalStateException("工具方法无法解析: " + toolObject.getClass().getName()
                            + "#" + specification.name());
                }
                ToolExecutor executor = new DefaultToolExecutor(toolObject, method);
                tools.add(new AgentTool(specification, executor));
            }
        }
        return List.copyOf(tools);
    }

    /**
     * 按工具名筛出子集，供不同阶段的 Agent 使用。
     *
     * 同一个工具对象可能同时提供抓取、试跑和读取能力；探查阶段只能用观察类工具，
     * 这里从声明层面裁掉不允许调用的工具，而不是靠提示词约束。
     *
     * @param tools        完整工具列表
     * @param allowedNames 允许使用的工具名
     * @return 只包含允许工具的新列表
     */
    public static List<AgentTool> select(List<AgentTool> tools, Set<String> allowedNames) {
        if (CollectionUtils.isEmpty(tools) || CollectionUtils.isEmpty(allowedNames)) {
            return List.of();
        }
        return tools.stream()
                .filter(tool -> allowedNames.contains(tool.specification().name()))
                .toList();
    }

    private static Method findMethod(Object toolObject, String toolName) {
        for (Method method : toolObject.getClass().getMethods()) {
            Tool annotation = method.getAnnotation(Tool.class);
            if (annotation == null) {
                continue;
            }
            String name = StringUtils.isBlank(annotation.name())
                    ? method.getName() : annotation.name();
            if (name.equals(toolName)) {
                return method;
            }
        }
        return null;
    }
}
