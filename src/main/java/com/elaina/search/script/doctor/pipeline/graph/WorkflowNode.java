package com.elaina.search.script.doctor.pipeline.graph;

import java.util.function.Predicate;

import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineStep;

/**
 * 工作流图里的一个节点：一个步骤，外加“什么时候才执行它”的判断。
 *
 * 节点本身不关心自己下一步去哪，走哪条边完全由 {@link WorkflowGraph} 里的边决定。
 * 这样同一个步骤可以被放在图的不同位置，也可以被多条边指向。
 *
 * @param step 真正干活的步骤
 * @param applicable 前置条件；不满足时不执行步骤，直接按“条件不满足”的边继续
 *
 * @author elaina
 */
public record WorkflowNode(PipelineStep step, Predicate<PipelineContext> applicable) {

    public WorkflowNode {
        if (step == null) {
            throw new IllegalStateException("工作流节点必须绑定一个步骤");
        }
        if (applicable == null) {
            throw new IllegalStateException("工作流节点的执行条件不能为空，无条件请用 true");
        }
        if (step.id() == null || step.id().isBlank()) {
            throw new IllegalStateException("工作流步骤必须有非空标识");
        }
    }

    /**
     * 节点标识，直接复用步骤标识，保证它和事件、步骤结果表里的 step_id 一致
     */
    public String id() {
        return step.id();
    }

    public boolean isApplicable(PipelineContext context) {
        return applicable.test(context);
    }
}
