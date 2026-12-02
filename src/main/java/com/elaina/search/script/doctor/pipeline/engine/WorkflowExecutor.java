package com.elaina.search.script.doctor.pipeline.engine;

import com.elaina.search.ai.trace.LlmCallContext;
import com.elaina.search.ai.trace.LlmCallScope;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.RoundResult;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.doctor.pipeline.graph.GraphRoute;
import com.elaina.search.script.doctor.pipeline.graph.WorkflowGraph;
import com.elaina.search.script.doctor.pipeline.graph.WorkflowNode;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 轮内工作流执行器：沿着工作流图一步一步往前走。
 *
 * 这里刻意保持“薄”：它只做四件事——查下一个节点、判断前置条件、执行步骤、按边路由。
 * “失败要不要重试”“跳过要不要记警告”这些策略全在 {@link WorkflowGraph} 的边里，
 * 所以以后调整流程不需要动这个类。
 *
 * 轮次循环也不在这里：一轮结束就返回结果，由 {@link ScriptWorkflowOrchestrator} 决定是否开下一轮。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class WorkflowExecutor {

    /**
     * 跳转次数下限保护。
     *
     * 静态边在构建时已经验证过无环，理论上不会死循环；
     * 但步骤结果里的动态跳转目标要到运行时才知道，所以这里再兜一层，
     * 配置写错时以“任务失败”收场，而不是把线程挂死。
     */
    private static final int MIN_MAX_TRANSITIONS = 16;

    private final StepExecutor stepExecutor;

    private final WorkflowGraph graph;

    public RoundResult execute(PipelineContext context) {
        int maxTransitions = Math.max(MIN_MAX_TRANSITIONS, graph.size() * 4);
        int transitions = 0;
        boolean firstExecutedStep = true;
        // 续跑时从失败节点开始；普通运行使用图的默认起点
        String nodeId = context.getStartNodeId() == null
                ? graph.startNodeId() : context.getStartNodeId();

        while (true) {
            // 每个节点边界都检查取消：用户点了取消之后不再启动下一个会联网或调模型的步骤
            if (context.isAborted()) {
                return new RoundResult.Aborted("任务已取消或已被重新开始");
            }

            WorkflowNode node = graph.node(nodeId);
            boolean applicable = node.isApplicable(context);
            StepOutcome outcome;
            if (applicable) {
                // 步骤执行期间把任务、修订、轮次和步骤写进模型调用作用域，审计记录才能定位到具体环节
                LlmCallContext callContext = LlmCallContext
                        .scriptTask(taskId(context), context.getRoundNo())
                        .withRevision(context.getRevisionId() > 0 ? context.getRevisionId() : null)
                        .withStep(context.getRoundNo(), node.id());
                try (LlmCallScope.Handle ignored = LlmCallScope.open(callContext)) {
                    outcome = stepExecutor.execute(context, node.step(), firstExecutedStep);
                }
                // 第一个真正执行的步骤负责把任务从排队推进到执行中
                firstExecutedStep = false;
            } else {
                outcome = StepOutcome.notApplicable(node.id());
            }

            GraphRoute route = graph.route(node.id(), outcome, context);
            if (route instanceof GraphRoute.Next next) {
                transitions++;
                if (transitions > maxTransitions) {
                    return new RoundResult.TerminalFailed("工作流跳转次数超过上限，疑似配置成环");
                }
                nodeId = next.nodeId();
                continue;
            }
            return ((GraphRoute.Finish) route).result();
        }
    }

    /**
     * 任务 ID 可能为空（理论上不应发生），审计记录允许缺失，不让作用域构造打断流程。
     */
    private Long taskId(PipelineContext context) {
        return context.getTask() == null ? null : context.getTask().getId();
    }
}
