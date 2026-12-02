package com.elaina.search.ai.runtime.loop;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.service.tool.ToolExecutor;

/**
 * Agent 循环中的一个可调用工具：声明 + 执行器。
 *
 * @author elaina
 */
public record AgentTool(ToolSpecification specification, ToolExecutor executor) {
}
