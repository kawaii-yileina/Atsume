package com.elaina.search.script.doctor.pipeline.graph;

/**
 * 脚本工作流节点标识。
 *
 * 落库到任务阶段、修订步骤和事件记录，读取外部字符串时先通过
 * {@link #fromName(String)} 收敛成枚举。
 *
 * @author elaina
 */
public enum ScriptPipelineNodeId {
    GENERATE("GENERATE", "生成脚本"),
    STATIC("STATIC", "静态检查"),
    AI_REVIEW("AI_REVIEW", "安全审核"),
    TEST("TEST", "沙箱实测"),
    PAGINATION("PAGINATION", "分页验收"),
    QUALITY("QUALITY", "内容质量");

    private final String name;

    private final String displayName;

    ScriptPipelineNodeId(String name, String displayName) {
        this.name = name;
        this.displayName = displayName;
    }

    public String getName() {
        return name;
    }

    /**
     * 中文展示名，用于错误信息和时间线摘要
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * 按落库的节点标识反查枚举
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
