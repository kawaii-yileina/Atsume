package com.elaina.search.ai.runtime.context.compaction;

/**
 * 上下文压缩器。
 *
 * 与具体 Agent 无关，聊天 Agent、脚本生成 Agent 和子 Agent 都可以复用。
 * 实现必须保证：系统消息前缀不被删除、工具调用与结果不被拆散、最近一轮始终保留。
 *
 * @author elaina
 */
@FunctionalInterface
public interface ContextCompactor {

    /**
     * 按请求压缩消息；实现不能返回 null。
     */
    CompactedContext compact(CompactionRequest request);
}
