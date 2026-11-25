package com.elaina.search.script.doctor.pipeline.graph;

import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.StepOutcome;

/**
 * 边被走过时顺手做的小动作。
 *
 * 把“记一条警告”这类副作用放在边上，而不是写在引擎的 if/else 里：
 * 以后哪条边需要额外行为，改配置就好，引擎不用动。
 *
 * @author elaina
 */
@FunctionalInterface
public interface EdgeEffect {

    /**
     * 什么都不做
     */
    static EdgeEffect none() {
        return (context, outcome) -> {
        };
    }

    /**
     * 记录一条“有未验证项”的警告。
     *
     * 只保留第一条：多个步骤都跳过时，用户需要知道的是第一个原因，
     * 后一条再覆盖会让任务状态显示得比实际更严重。
     */
    static EdgeEffect warnOnce() {
        return (context, outcome) -> {
            if (context.getWarningMessage() == null) {
                context.setWarningMessage(outcome.summary());
            }
        };
    }

    /**
     * @param context 本轮上下文
     * @param outcome 刚结束的步骤结果
     */
    void apply(PipelineContext context, StepOutcome outcome);
}
