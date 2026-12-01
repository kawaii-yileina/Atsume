package com.elaina.search.script.doctor.pipeline.graph;

import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.OutcomeKind;

/**
 * 工作流图中的一条边：从某个节点出发，遇到某种结果，去某个地方。
 *
 * 失败结果可以再按 {@link FailureCause} 细分，读起来就是一句话：
 * “STATIC 节点在 FAIL 且归因为脚本问题时，结束本轮并重试”。
 *
 * @param fromId 出发节点；为 null 表示这是“所有节点通用的默认边”
 * @param kind 触发的步骤结果种类
 * @param cause 失败归因；为 null 表示不区分归因
 * @param target 去向
 * @param effect 走过这条边时的附带动作
 *
 * @author elaina
 */
public record WorkflowEdge(String fromId, OutcomeKind kind, FailureCause cause,
                           EdgeTarget target, EdgeEffect effect) {

    public WorkflowEdge {
        if (kind == null) {
            throw new IllegalStateException("边必须声明触发的结果种类");
        }
        if (target == null) {
            throw new IllegalStateException("边必须声明去向");
        }
        if (effect == null) {
            throw new IllegalStateException("边效果不能为空，无副作用请用 EdgeEffect.none()");
        }
    }

    /**
     * 这条边是不是全局默认边
     */
    public boolean isDefault() {
        return fromId == null;
    }
}
