package com.elaina.search.script.doctor.pipeline.graph;


/**
 * ClassName: ScriptPipelineNodeId
 * Package: com.elaina.search.script.doctor.pipeline.graph
 * Description:
 *
 * @Author: 灰之魔女-伊蕾娜
 * @Create: 2026/11/25 22:51
 * @Version:
 */
public enum ScriptPipelineNodeId {
    GENERATE("GENERATE"),
    STATIC("STATIC"),
    AI_REVIEW("AI_REVIEW"),
    TEST("TEST"),
    PAGINATION("PAGINATION"),
    QUALITY("QUALITY");

    private final String name;

    public String getName() {
        return name;
    }

    ScriptPipelineNodeId(String name) {
        this.name = name;
    }

    /**
     * 按落库的节点标识反查枚举。
     *
     * 任务阶段、修订步骤和历史数据里存的都是字符串，读取时必须先收敛成枚举，
     * 避免在业务代码里继续写 {@code "STATIC"} 这类字面量。
     */
    public static ScriptPipelineNodeId fromName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (ScriptPipelineNodeId nodeId : values()) {
            if (nodeId.name.equals(name)) {
                return nodeId;
            }
        }
        return null;
    }
}
