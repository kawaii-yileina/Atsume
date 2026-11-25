package com.elaina.search.script.doctor.pipeline.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import com.elaina.search.script.doctor.pipeline.OutcomeKind;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.RoundResult;
import com.elaina.search.script.doctor.pipeline.StepOutcome;

/**
 * 脚本开发的工作流图。
 *
 * 一句话解释这张图：节点是“要做的事”，边是“做完之后按结果去哪”。
 * 现在的默认计划是一条直线，外加一条统一的失败退路：
 *
 * 生成 → 静态检查 → AI 审查 → 沙箱实测 → 分页验证 → 质量评估 → 本轮通过
 * 任意一步未通过 → 本轮失败，带着反馈交给下一轮重新生成
 *
 * 几个刻意的设计取舍：
 *
 * 1. 图是无环的：一轮里只能往前走，不允许回到已经执行过的节点。
 *    需要“重新来一遍”时，由外层编排器开新的一轮，上下文全部重建，避免半成品状态。
 * 2. 引擎不认识具体步骤，也不认识“通过/失败”的语义，只按 {@link OutcomeKind} 查边。
 *    新增步骤、新增结果类型、调整去向，都只改配置，不改引擎。
 * 3. 边可以在构建时统一校验：目标节点是否存在、是否形成环、关键结果有没有声明去向。
 *    配置写错在启动时就报错，不会等到用户点了“开始生成”才炸。
 *
 * @author elaina
 */
public final class WorkflowGraph {

    /**
     * 每个节点必须能处理的三种“正常往前走”的结果。
     * 其余结果（失败、取消、跳转）由默认边兜底，节点不用重复声明。
     */
    private static final Set<OutcomeKind> REQUIRED_PER_NODE = EnumSet.of(
            OutcomeKind.PASS, OutcomeKind.SKIP, OutcomeKind.NOT_APPLICABLE);

    /**
     * 全局默认边：没有为某个节点单独声明时，就按这里的规则走。
     * 这些是“所有步骤都一样的兜底”，写死在这里是为了不让每个节点重复六遍。
     */
    private static final Map<OutcomeKind, EdgeTarget> BUILT_IN_DEFAULTS = Map.of(
            OutcomeKind.FAIL, new EdgeTarget.RetryRound(),
            OutcomeKind.TERMINAL_FAIL, new EdgeTarget.AbortTask(),
            OutcomeKind.ABORTED, new EdgeTarget.AbortRound(),
            OutcomeKind.BRANCH, new EdgeTarget.DynamicBranch());

    private final Map<String, WorkflowNode> nodes;

    /**
     * 节点自己声明过的边，按“节点 → 结果种类”索引
     */
    private final Map<String, Map<OutcomeKind, WorkflowEdge>> explicitEdges;

    /**
     * 节点没有声明时使用的默认边
     */
    private final Map<OutcomeKind, WorkflowEdge> defaultEdges;

    private final String startNodeId;

    private WorkflowGraph(Map<String, WorkflowNode> nodes,
                          Map<String, Map<OutcomeKind, WorkflowEdge>> explicitEdges,
                          Map<OutcomeKind, WorkflowEdge> defaultEdges,
                          String startNodeId) {
        this.nodes = Map.copyOf(nodes);
        this.explicitEdges = Map.copyOf(explicitEdges);
        this.defaultEdges = Map.copyOf(defaultEdges);
        this.startNodeId = startNodeId;
    }

    public static Builder builder() {
        return new Builder();
    }

    public String startNodeId() {
        return startNodeId;
    }

    public int size() {
        return nodes.size();
    }

    public WorkflowNode node(String nodeId) {
        WorkflowNode node = nodes.get(nodeId);
        if (node == null) {
            // 走到这里说明图的校验漏了；宁可立刻报错，也不要让任务卡在“执行中”
            throw new IllegalStateException("工作流节点不存在：" + nodeId);
        }
        return node;
    }

    /**
     * 按“从哪个节点出发 + 步骤结果”查下一步。
     *
     * 这是引擎唯一会调用的路由方法：先找节点自己声明的边，再退到全局默认边。
     * 找不到边说明配置漏了，直接以不可重试的失败结束，避免任务静默卡住。
     *
     * @param fromId 刚执行完的节点
     * @param outcome 步骤结果
     * @param context 本轮上下文，边的附带动作可能需要写入警告或失败节点
     */
    public GraphRoute route(String fromId, StepOutcome outcome, PipelineContext context) {
        WorkflowEdge edge = findEdge(fromId, outcome.kind());
        if (edge == null) {
            return new GraphRoute.Finish(new RoundResult.TerminalFailed(
                    "工作流节点 " + fromId + " 没有声明“" + outcome.kind().displayName() + "”的去向"));
        }
        // 先做边上的附带动作，再决定去哪；顺序反过来会导致“走了边但没记警告”
        edge.effect().apply(context, outcome);
        return edge.target().resolve(new EdgeTarget.Context(
                context, fromId, outcome, nodes.keySet()));
    }

    private WorkflowEdge findEdge(String fromId, OutcomeKind kind) {
        Map<OutcomeKind, WorkflowEdge> nodeEdges = explicitEdges.get(fromId);
        if (nodeEdges != null) {
            WorkflowEdge edge = nodeEdges.get(kind);
            if (edge != null) {
                return edge;
            }
        }
        return defaultEdges.get(kind);
    }

    /**
     * 图构建器。
     *
     * 用法分三步，读起来就是“先摆节点，再连边，最后补兜底”：
     *
     *     WorkflowGraph.builder()
     *         .start(ScriptPipelineNodeId.GENERATE.getName())
     *         .add(generateStep)
     *         .add(staticCheckStep)
     *         .edge(ScriptPipelineNodeId.GENERATE.getName(), PASS).to(ScriptPipelineNodeId.STATIC.getName())
     *         ...
     *         .defaultOn(FAIL).retryRound()
     *         .build();
     */
    public static final class Builder {

        private final Map<String, WorkflowNode> nodes = new LinkedHashMap<>();

        private final List<EdgeDraft> edgeDrafts = new ArrayList<>();

        private final Map<OutcomeKind, EdgeDraft> defaultDrafts = new EnumMap<>(OutcomeKind.class);

        private String startNodeId;

        /**
         * 最近一次声明的边，供 {@link #withEffect} 使用
         */
        private EdgeDraft lastDraft;

        /**
         * 指定本轮从哪个节点开始。不指定会在构建时报错，避免“图有了但不知道从哪跑”。
         */
        public Builder start(String nodeId) {
            this.startNodeId = nodeId;
            return this;
        }

        /**
         * 添加一个无条件执行的节点
         */
        public Builder add(PipelineStep step) {
            return add(step, context -> true);
        }

        /**
         * 添加一个带前置条件的节点；条件不满足时按“条件不满足”的边走，不执行步骤
         */
        public Builder add(PipelineStep step, Predicate<PipelineContext> applicable) {
            WorkflowNode node = new WorkflowNode(step, applicable);
            if (nodes.putIfAbsent(node.id(), node) != null) {
                throw new IllegalStateException("工作流节点标识重复：" + node.id());
            }
            return this;
        }

        /**
         * 从某个节点出发、遇到某种结果时走哪条边
         */
        public EdgeSpec edge(String fromId, OutcomeKind kind) {
            EdgeDraft draft = new EdgeDraft(fromId, kind);
            edgeDrafts.add(draft);
            lastDraft = draft;
            return new EdgeSpec(this, draft);
        }

        /**
         * 给所有节点补一条默认边；节点自己声明过同种结果时，以节点声明为准
         */
        public EdgeSpec defaultOn(OutcomeKind kind) {
            EdgeDraft draft = new EdgeDraft(null, kind);
            if (defaultDrafts.putIfAbsent(kind, draft) != null) {
                throw new IllegalStateException("默认边重复声明：" + kind.displayName());
            }
            lastDraft = draft;
            return new EdgeSpec(this, draft);
        }

        /**
         * 给刚刚声明的那条边加一个附带动作，例如“跳过时记一条警告”
         */
        public Builder withEffect(EdgeEffect effect) {
            if (lastDraft == null) {
                throw new IllegalStateException("请先声明一条边，再为它设置附带动作");
            }
            lastDraft.effect = effect == null ? EdgeEffect.none() : effect;
            return this;
        }

        public WorkflowGraph build() {
            if (nodes.isEmpty()) {
                throw new IllegalStateException("工作流图至少需要一个节点");
            }
            if (startNodeId == null || !nodes.containsKey(startNodeId)) {
                throw new IllegalStateException("工作流起点未指定，或者指向了不存在的节点：" + startNodeId);
            }

            Map<String, Map<OutcomeKind, WorkflowEdge>> explicit = new HashMap<>();
            for (EdgeDraft draft : edgeDrafts) {
                if (draft.target == null) {
                    throw new IllegalStateException(
                            "边 " + draft.fromId + "/" + draft.kind.displayName() + " 没有声明去向");
                }
                if (!nodes.containsKey(draft.fromId)) {
                    throw new IllegalStateException("边的出发节点不存在：" + draft.fromId);
                }
                WorkflowEdge edge = draft.toEdge();
                Map<OutcomeKind, WorkflowEdge> nodeEdges =
                        explicit.computeIfAbsent(edge.fromId(), key -> new EnumMap<>(OutcomeKind.class));
                if (nodeEdges.putIfAbsent(edge.kind(), edge) != null) {
                    throw new IllegalStateException("节点 " + edge.fromId()
                            + " 对“" + edge.kind().displayName() + "”声明了多条边");
                }
            }

            Map<OutcomeKind, WorkflowEdge> defaults = new EnumMap<>(OutcomeKind.class);
            // 先放内置兜底，再让配置里的默认边覆盖
            BUILT_IN_DEFAULTS.forEach((kind, target) ->
                    defaults.put(kind, new WorkflowEdge(null, kind, target, EdgeEffect.none())));
            defaultDrafts.forEach((kind, draft) -> {
                if (draft.target == null) {
                    throw new IllegalStateException("默认边 " + kind.displayName() + " 没有声明去向");
                }
                defaults.put(kind, draft.toEdge());
            });

            // “跳过”和“条件不满足”没有单独声明时，跟着这个节点的“通过”边继续走。
            // 这样普通节点不用为这两种结果重复写边，只有像分页验证这种“跳过要记警告”的节点才单独声明。
            nodes.keySet().forEach(nodeId -> mirrorPassEdge(nodeId, explicit));

            validateCoverage(explicit);
            validateTargets(explicit, defaults);
            validateAcyclic(explicit);

            return new WorkflowGraph(nodes, explicit, defaults, startNodeId);
        }

        /**
         * 把“通过”边的去向复制给“跳过”和“条件不满足”，只复制去向，不复制附带动作
         */
        private void mirrorPassEdge(String nodeId,
                                    Map<String, Map<OutcomeKind, WorkflowEdge>> explicit) {
            Map<OutcomeKind, WorkflowEdge> nodeEdges =
                    explicit.computeIfAbsent(nodeId, key -> new EnumMap<>(OutcomeKind.class));
            WorkflowEdge passEdge = nodeEdges.get(OutcomeKind.PASS);
            if (passEdge == null) {
                return;
            }
            for (OutcomeKind kind : List.of(OutcomeKind.SKIP, OutcomeKind.NOT_APPLICABLE)) {
                nodeEdges.putIfAbsent(kind,
                        new WorkflowEdge(nodeId, kind, passEdge.target(), EdgeEffect.none()));
            }
        }

        private void validateCoverage(Map<String, Map<OutcomeKind, WorkflowEdge>> explicit) {
            nodes.keySet().forEach(nodeId -> {
                Map<OutcomeKind, WorkflowEdge> nodeEdges = explicit.getOrDefault(nodeId, Map.of());
                for (OutcomeKind kind : REQUIRED_PER_NODE) {
                    if (!nodeEdges.containsKey(kind)) {
                        throw new IllegalStateException("节点 " + nodeId + " 没有声明“"
                                + kind.displayName() + "”的去向，请用 edge(\"" + nodeId + "\", "
                                + kind.name() + ").to(...) 补上");
                    }
                }
            });
        }

        private void validateTargets(Map<String, Map<OutcomeKind, WorkflowEdge>> explicit,
                                     Map<OutcomeKind, WorkflowEdge> defaults) {
            List<WorkflowEdge> all = new ArrayList<>(defaults.values());
            explicit.values().forEach(nodeEdges -> all.addAll(nodeEdges.values()));
            for (WorkflowEdge edge : all) {
                if (edge.target() instanceof EdgeTarget.ToNode toNode
                        && !nodes.containsKey(toNode.nodeId())) {
                    throw new IllegalStateException("边指向了不存在的节点：" + toNode.nodeId()
                            + "（来自 " + (edge.isDefault() ? "默认边" : edge.fromId()) + "）");
                }
            }
        }

        /**
         * 环检测：无环图是一轮内只能往前走的前提。
         * 用深度优先搜索记录“正在走的路径”，一旦回到路径上的节点就说明成环。
         */
        private void validateAcyclic(Map<String, Map<OutcomeKind, WorkflowEdge>> explicit) {
            Map<String, Set<String>> adjacency = new HashMap<>();
            explicit.forEach((fromId, nodeEdges) -> {
                Set<String> targets = new HashSet<>();
                nodeEdges.values().forEach(edge -> {
                    if (edge.target() instanceof EdgeTarget.ToNode toNode) {
                        targets.add(toNode.nodeId());
                    }
                });
                adjacency.put(fromId, targets);
            });

            Map<String, Integer> states = new HashMap<>();
            Deque<String> path = new ArrayDeque<>();
            for (String nodeId : nodes.keySet()) {
                if (states.getOrDefault(nodeId, 0) == 0) {
                    walk(nodeId, adjacency, states, path);
                }
            }
        }

        private void walk(String nodeId, Map<String, Set<String>> adjacency,
                          Map<String, Integer> states, Deque<String> path) {
            states.put(nodeId, 1);
            path.addLast(nodeId);
            for (String next : adjacency.getOrDefault(nodeId, Set.of())) {
                int state = states.getOrDefault(next, 0);
                if (state == 1) {
                    throw new IllegalStateException("工作流图存在环：" + renderCycle(path, next)
                            + "。无环图不允许回到已经执行过的节点；需要重来请交给外层开新一轮");
                }
                if (state == 0) {
                    walk(next, adjacency, states, path);
                }
            }
            path.removeLast();
            states.put(nodeId, 2);
        }

        private String renderCycle(Deque<String> path, String repeated) {
            List<String> nodesOnPath = new ArrayList<>(path);
            int start = nodesOnPath.indexOf(repeated);
            List<String> cycle = new ArrayList<>(nodesOnPath.subList(Math.max(start, 0), nodesOnPath.size()));
            cycle.add(repeated);
            return String.join(" → ", cycle);
        }
    }

    /**
     * 边声明到一半的中间对象，只为了把 {@code .to(...)} / {@code .retryRound()} 读成一句话。
     * 每个方法都返回外层构建器，所以可以继续往下写 {@code .withEffect(...)} 或声明下一条边。
     */
    public static final class EdgeSpec {

        private final Builder owner;

        private final EdgeDraft draft;

        private EdgeSpec(Builder owner, EdgeDraft draft) {
            this.owner = owner;
            this.draft = draft;
        }

        public Builder to(String nodeId) {
            draft.target = new EdgeTarget.ToNode(nodeId);
            return owner;
        }

        public Builder finishRound() {
            draft.target = new EdgeTarget.FinishRound();
            return owner;
        }

        public Builder retryRound() {
            draft.target = new EdgeTarget.RetryRound();
            return owner;
        }

        public Builder abortTask() {
            draft.target = new EdgeTarget.AbortTask();
            return owner;
        }

        public Builder abortRound() {
            draft.target = new EdgeTarget.AbortRound();
            return owner;
        }

        public Builder dynamicBranch() {
            draft.target = new EdgeTarget.DynamicBranch();
            return owner;
        }
    }

    /**
     * 构建期可变对象，build 时转成不可变的 {@link WorkflowEdge}
     */
    private static final class EdgeDraft {

        private final String fromId;

        private final OutcomeKind kind;

        private EdgeTarget target;

        private EdgeEffect effect = EdgeEffect.none();

        private EdgeDraft(String fromId, OutcomeKind kind) {
            if (kind == null) {
                throw new IllegalStateException("边必须声明触发的结果种类");
            }
            this.fromId = fromId;
            this.kind = kind;
        }

        private WorkflowEdge toEdge() {
            return new WorkflowEdge(fromId, kind, target, effect);
        }
    }
}
