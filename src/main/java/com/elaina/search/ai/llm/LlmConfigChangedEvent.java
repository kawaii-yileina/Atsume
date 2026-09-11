package com.elaina.search.ai.llm;

/**
 * LLM 配置变更事件：管理员更新后发布，注册表据此运行时刷新（无需重启）
 *
 * @param role 变更的角色（null 表示全部）
 * @author elaina
 */
public record LlmConfigChangedEvent(LlmRole role) {
}
