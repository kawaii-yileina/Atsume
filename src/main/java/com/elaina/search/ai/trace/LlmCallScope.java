package com.elaina.search.ai.trace;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 线程内的模型调用作用域。
 *
 * 调用方在执行可能触发模型的逻辑前 {@link #open(LlmCallContext)}，模型监听器读取
 * {@link #current()} 得到任务、轮次、步骤和会话。作用域支持嵌套：内层关闭后自动恢复外层，
 * 线程结束时清空 ThreadLocal，避免线程池复用时串任务。
 *
 * 流式对话的回调线程由模型客户端调度，只有发起流请求的那次调用能继承作用域；
 * 后续工具轮次仍会记录角色、模型、请求与响应，只是没有会话关联。
 *
 * @author elaina
 */
public final class LlmCallScope {

    private static final ThreadLocal<Deque<LlmCallContext>> STACK =
            ThreadLocal.withInitial(ArrayDeque::new);

    private LlmCallScope() {
    }

    /**
     * 打开作用域；必须用 try-with-resources 关闭。
     */
    public static Handle open(LlmCallContext context) {
        LlmCallContext safe = context == null ? LlmCallContext.NONE : context;
        STACK.get().push(safe);
        return new Handle(safe);
    }

    /**
     * 当前线程最内层的作用域；没有打开时返回 {@link LlmCallContext#NONE}。
     */
    public static LlmCallContext current() {
        Deque<LlmCallContext> stack = STACK.get();
        LlmCallContext context = stack.peek();
        return context == null ? LlmCallContext.NONE : context;
    }

    /**
     * 作用域句柄：关闭时只移除自己压入的那一层，避免误伤并发打开的外层作用域。
     */
    public static final class Handle implements AutoCloseable {

        private final LlmCallContext context;

        private boolean closed;

        private Handle(LlmCallContext context) {
            this.context = context;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            Deque<LlmCallContext> stack = STACK.get();
            if (stack.peek() == context) {
                stack.pop();
            } else {
                stack.remove(context);
            }
            if (stack.isEmpty()) {
                STACK.remove();
            }
        }
    }
}
