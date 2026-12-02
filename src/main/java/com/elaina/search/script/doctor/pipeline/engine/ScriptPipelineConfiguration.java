package com.elaina.search.script.doctor.pipeline.engine;

import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.OutcomeKind;
import com.elaina.search.script.doctor.pipeline.graph.EdgeEffect;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.graph.WorkflowGraph;
import com.elaina.search.script.doctor.pipeline.step.AiReviewStep;
import com.elaina.search.script.doctor.pipeline.step.GenerateStep;
import com.elaina.search.script.doctor.pipeline.step.PaginationStep;
import com.elaina.search.script.doctor.pipeline.step.QualityGateStep;
import com.elaina.search.script.doctor.pipeline.step.SandboxTestStep;
import com.elaina.search.script.doctor.pipeline.step.StaticCheckStep;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 脚本开发工作流装配：把“有哪些步骤、步骤之间怎么走”集中写在一处。
 *
 * 读法提醒：{@code edge(ScriptPipelineNodeId.STATIC.getName(), OutcomeKind.FAIL)} 读作
 * “静态检查这个节点、结果为未通过时”，后面的 {@code retryRound()} 读作“结束本轮，交给下一轮重新生成”。
 *
 * @author elaina
 */
@Configuration
public class ScriptPipelineConfiguration {

    /**
     * 默认的脚本开发工作流。
     *
     * 整体是一条直线：生成 → 静态检查 → AI 审查 → 沙箱实测 → 分页验证 → 质量评估 → 本轮通过。
     * 除了分页验证外，任何一步失败都结束本轮，由外层编排器带着失败原因重新生成整份脚本。
     */
    @Bean
    public WorkflowGraph scriptDevelopmentWorkflow(GenerateStep generateStep,
                                                   StaticCheckStep staticCheckStep,
                                                   AiReviewStep aiReviewStep,
                                                   SandboxTestStep sandboxTestStep,
                                                   PaginationStep paginationStep,
                                                   QualityGateStep qualityGateStep) {
        WorkflowGraph.Builder graph = WorkflowGraph.builder()
                // 每轮都从“生成脚本”开始。修复任务也一样：先拿原脚本当底稿生成新修订
                .start(ScriptPipelineNodeId.GENERATE.getName())
                // 下面是流程图里的节点，顺序不影响执行，真正决定走向的是后面的边
                .add(generateStep)
                .add(staticCheckStep)
                .add(aiReviewStep)
                .add(sandboxTestStep)
                .add(paginationStep)
                .add(qualityGateStep);

        // ---------- 正常通过：一步接一步往前走 ----------
        graph.edge(ScriptPipelineNodeId.GENERATE.getName(), OutcomeKind.PASS).to(ScriptPipelineNodeId.STATIC.getName());
        graph.edge(ScriptPipelineNodeId.STATIC.getName(), OutcomeKind.PASS).to(ScriptPipelineNodeId.AI_REVIEW.getName());
        graph.edge(ScriptPipelineNodeId.AI_REVIEW.getName(), OutcomeKind.PASS).to(ScriptPipelineNodeId.TEST.getName());
        graph.edge(ScriptPipelineNodeId.TEST.getName(), OutcomeKind.PASS).to(ScriptPipelineNodeId.PAGINATION.getName());
        graph.edge(ScriptPipelineNodeId.PAGINATION.getName(), OutcomeKind.PASS).to(ScriptPipelineNodeId.QUALITY.getName());
        // 最后一步通过就是本轮成功：修订会被标记成“可启用”，任务结束
        graph.edge(ScriptPipelineNodeId.QUALITY.getName(), OutcomeKind.PASS).finishRound();

        // ---------- 分页验证的特殊处理 ----------
        // 分页验证要连源站翻页，可能因为目标站点本身就没有分页而验证不了。
        // 这种情况不算脚本写错，所以继续走质量评估，但要记一条警告：
        // 任务会显示成“已产出脚本，有未验证项”，而不是假装一切正常。
        graph.edge(ScriptPipelineNodeId.PAGINATION.getName(), OutcomeKind.SKIP).to(ScriptPipelineNodeId.QUALITY.getName()).withEffect(EdgeEffect.warnOnce());

        // ---------- 所有节点共用的兜底规则 ----------
        // 脚本自身的问题：结束本轮，带着反馈交给下一轮重新生成
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.SCRIPT_DEFECT).retryRound();
        // 源站问题、模型服务不可用：结束任务，保留当前脚本和续跑点
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.SOURCE_UNAVAILABLE).failTask();
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.SOURCE_DENIED).failTask();
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.MODEL_UNAVAILABLE).failTask();
        // 模型输出不合法：在当前节点重试一次，仍失败才结束任务
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.MODEL_OUTPUT_INVALID).retryStep(2);
        // 预算耗尽：保留当前脚本和续跑点，调整预算或稍后可继续验证
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.BUDGET_EXCEEDED).failTask();
        // 内部错误：在当前节点重试一次，仍失败才结束任务
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.INTERNAL_ERROR).retryStep(2);
        // 执行成功但零结果且证据不足：结束任务，下一轮用更多关键词从沙箱实测续跑
        graph.defaultOn(OutcomeKind.FAIL, FailureCause.INCONCLUSIVE).failTask();
        // 生成模型不可用这类问题重试也没用，直接结束任务，避免白跑几轮
        graph.defaultOn(OutcomeKind.TERMINAL_FAIL).abortTask();
        // 用户取消或这次运行被更新的运行取代：立刻停，任务保持取消态
        graph.defaultOn(OutcomeKind.ABORTED).abortRound();
        // 步骤自己想跳转时，目标由步骤结果给出（当前默认流程没有步骤用到）
        graph.defaultOn(OutcomeKind.BRANCH).dynamicBranch();

        // 另外两种结果不用声明：节点没有单独写“跳过”和“条件不满足”的边时，
        // 会自动沿着这个节点的“通过”边继续走，只是不会产生警告。
        return graph.build();
    }
}
