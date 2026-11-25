package com.elaina.search.script.doctor.pipeline;

import java.util.List;

/**
 * 一轮工作流的执行结果。
 *
 * @author elaina
 */
public sealed interface RoundResult {

    /**
     * 轮内全部步骤通过，可以进入收尾
     */
    record Passed() implements RoundResult {
    }

    /**
     * 轮内某一步失败，feedback 交给下一轮生成
     */
    record Failed(List<String> feedback, String summary) implements RoundResult {
    }

    /**
     * 用户取消或运行代次失效
     */
    record Aborted(String message) implements RoundResult {
    }

    /**
     * 不可重试的失败，直接结束任务
     */
    record TerminalFailed(String message) implements RoundResult {
    }
}
