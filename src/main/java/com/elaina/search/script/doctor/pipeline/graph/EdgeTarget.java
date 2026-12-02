package com.elaina.search.script.doctor.pipeline.graph;

import java.util.Set;

import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.RoundResult;
import com.elaina.search.script.doctor.pipeline.StepOutcome;

/**
 * 一条边走到头之后要去哪，以及到了之后怎么收场。
 *
 * 这里用“每个去向自己实现 resolve”而不是在引擎里写一串 if/else：
 * 以后再出现新的收场方式（例如“暂停任务等用户确认”），只要新增一个实现类，
 * 引擎和图都不用改。这是本项目里开闭原则最直接的落点。
 *
 * @author elaina
 */
public sealed interface EdgeTarget {

    /**
     * 把“去向”翻译成引擎能执行的动作
     *
     * @param context 决策所需的最小上下文
     */
    GraphRoute resolve(Context context);

    /**
     * 决策上下文：本轮上下文、出发节点、步骤结果、当前图里有哪些节点
     */
    record Context(PipelineContext pipeline, String fromId, StepOutcome outcome,
                   Set<String> nodeIds) {
    }

    /**
     * 去图里的另一个节点
     */
    record ToNode(String nodeId) implements EdgeTarget {

        public ToNode {
            if (nodeId == null || nodeId.isBlank()) {
                throw new IllegalStateException("边的目标节点标识不能为空");
            }
        }

        @Override
        public GraphRoute resolve(Context context) {
            return new GraphRoute.Next(nodeId);
        }
    }

    /**
     * 本轮全部通过，结束本轮并走成功收尾
     */
    record FinishRound() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            return new GraphRoute.Finish(new RoundResult.Passed());
        }
    }

    /**
     * 本轮失败，把失败反馈交给下一轮重新生成。
     * 外层编排器仍然负责“最多几轮”，图只负责说“这一轮到此为止”。
     */
    record RetryRound() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            // 记下失败节点：修复任务下一轮生成时会参考它
            context.pipeline().setFailedStepId(context.fromId());
            return new GraphRoute.Finish(new RoundResult.Failed(
                    context.outcome().feedback(), context.outcome().summary()));
        }
    }

    /**
     * 不可重试的失败，直接结束整个任务
     */
    record AbortTask() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            return new GraphRoute.Finish(
                    new RoundResult.TerminalFailed(context.outcome().summary()));
        }
    }

    /**
     * 结束本轮并结束整个任务，同时记录失败节点和归因。
     * 归因可续跑时，编排器会据此写入续跑点，下次重试复用当前修订。
     */
    record FailTask() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            recordFailure(context);
            return new GraphRoute.Finish(new RoundResult.TerminalFailed(context.outcome().summary()));
        }
    }

    /**
     * 在当前节点原地重试，最多执行 maxAttempts 次（含第一次）。
     * 超过上限后按终止处理，并记录续跑点。
     */
    record RetryStep(int maxAttempts) implements EdgeTarget {

        public RetryStep {
            if (maxAttempts < 1) {
                throw new IllegalStateException("节点重试次数至少为 1");
            }
        }

        @Override
        public GraphRoute resolve(Context context) {
            if (context.pipeline().currentAttempt() < maxAttempts) {
                return new GraphRoute.Next(context.fromId());
            }
            recordFailure(context);
            return new GraphRoute.Finish(new RoundResult.TerminalFailed(context.outcome().summary()));
        }
    }

    /**
     * 记录失败节点和归因，供编排器生成续跑点与用户可读原因
     */
    private static void recordFailure(Context context) {
        context.pipeline().setFailedStepId(context.fromId());
        if (context.outcome() instanceof StepOutcome.Fail fail) {
            context.pipeline().setFailureCause(fail.cause());
        }
    }

    /**
     * 用户取消或运行代次失效，任务保持取消态
     */
    record AbortRound() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            return new GraphRoute.Finish(new RoundResult.Aborted(context.outcome().summary()));
        }
    }

    /**
     * 目标不由配置写死，而是由步骤结果里的 branchTargetId 决定。
     * 因为构建时无法校验，所以这里要再查一次目标是否存在。
     */
    record DynamicBranch() implements EdgeTarget {

        @Override
        public GraphRoute resolve(Context context) {
            String branchTarget = context.outcome().branchTargetId();
            if (branchTarget == null || !context.nodeIds().contains(branchTarget)) {
                return new GraphRoute.Finish(
                        new RoundResult.TerminalFailed("工作流跳转目标不存在：" + branchTarget));
            }
            return new GraphRoute.Next(branchTarget);
        }
    }
}
