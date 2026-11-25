package com.elaina.search.script.doctor.pipeline.graph;

import com.elaina.search.script.doctor.pipeline.RoundResult;

/**
 * 查完一条边之后的结果：要么去下一个节点，要么本轮到此结束。
 *
 * 引擎只按这两种情况分支，不再判断“是成功还是失败”——
 * 具体收场方式已经在 {@link EdgeTarget} 里决定好了。
 *
 * @author elaina
 */
public sealed interface GraphRoute {

    /**
     * 继续执行下一个节点
     */
    record Next(String nodeId) implements GraphRoute {
    }

    /**
     * 本轮结束，带上最终结果
     */
    record Finish(RoundResult result) implements GraphRoute {
    }
}
