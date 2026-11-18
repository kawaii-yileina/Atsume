package com.elaina.search.ai.agent;

import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.observability.api.event.AiServiceCompletedEvent;
import dev.langchain4j.observability.api.event.AiServiceStartedEvent;
import dev.langchain4j.observability.api.listener.AiServiceListener;
import lombok.extern.slf4j.Slf4j;

/**
 * Agent 轨迹可观测（P1）：为每次 AiService 调用输出统一关联标识
 * （invocationId / 接口 / 会话 / 耗时 / 是否产出结果），
 * 配合工具级日志即可还原"哪一轮、调了哪些工具、耗时多久、结果如何"。
 *
 * @author elaina
 */
@Slf4j
public final class AgentTraceListeners {

    private AgentTraceListeners() {
    }

    /**
     * 每轮开始
     */
    public static final class Started implements AiServiceListener<AiServiceStartedEvent> {

        @Override
        public Class<AiServiceStartedEvent> getEventClass() {
            return AiServiceStartedEvent.class;
        }

        @Override
        public void onEvent(AiServiceStartedEvent event) {
            InvocationContext context = event.invocationContext();
            log.info("agent turn start, invocationId={}, interface={}, memoryId={}",
                    context.invocationId(), context.interfaceName(), context.chatMemoryId());
        }
    }

    /**
     * 每轮结束（含耗时与是否产出结果）
     */
    public static final class Completed implements AiServiceListener<AiServiceCompletedEvent> {

        @Override
        public Class<AiServiceCompletedEvent> getEventClass() {
            return AiServiceCompletedEvent.class;
        }

        @Override
        public void onEvent(AiServiceCompletedEvent event) {
            InvocationContext context = event.invocationContext();
            long elapsedMs = context.timestamp() == null
                    ? -1 : System.currentTimeMillis() - context.timestamp().toEpochMilli();
            log.info("agent turn complete, invocationId={}, memoryId={}, elapsedMs={}, hasResult={}",
                    context.invocationId(), context.chatMemoryId(), elapsedMs, event.result().isPresent());
        }
    }
}
