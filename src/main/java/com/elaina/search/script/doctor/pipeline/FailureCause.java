package com.elaina.search.script.doctor.pipeline;

/**
 * 步骤失败的归因，工作流图按它选择处置方式。
 *
 * 步骤只报告“失败原因属于哪一类”，具体是重写脚本、重试当前节点还是终止任务，
 * 由 {@code ScriptPipelineConfiguration} 里的边决定。新增归因时扩展本枚举并补一条边即可。
 *
 * @author elaina
 */
public enum FailureCause {

    /**
     * 脚本自身的问题：静态违规、结构非法、分页逻辑错误、字段缺失
     */
    SCRIPT_DEFECT("脚本问题", false),

    /**
     * 源站暂时不可用：429/503、连接重置、超时、验证页
     */
    SOURCE_UNAVAILABLE("源站暂时不可用", true),

    /**
     * 源站拒绝访问：401/403、需要登录或防盗链
     */
    SOURCE_DENIED("源站拒绝访问", true),

    /**
     * 模型服务不可用：401/402/429/5xx、超时、连接失败
     */
    MODEL_UNAVAILABLE("模型服务不可用", true),

    /**
     * 模型输出无法解析：截断、非法 JSON、缺少必要字段
     */
    MODEL_OUTPUT_INVALID("模型输出无法解析", true),

    /**
     * 内部错误：沙箱队列满、线程中断、未预期异常
     */
    INTERNAL_ERROR("内部错误", true),

    /**
     * 任务 token 预算耗尽：保留当前脚本，稍后可从失败节点续跑
     */
    BUDGET_EXCEEDED("token 预算耗尽", true),

    /**
     * 证据不足：执行成功但零结果，无法判断是脚本还是站点
     */
    INCONCLUSIVE("证据不足", true);

    private final String displayName;

    private final boolean resumable;

    FailureCause(String displayName, boolean resumable) {
        this.displayName = displayName;
        this.resumable = resumable;
    }

    /**
     * 中文展示名，用于错误信息和时间线摘要
     */
    public String displayName() {
        return displayName;
    }

    /**
     * 是否值得保留当前脚本并从失败节点继续。
     * 脚本问题需要重新生成，其余原因都可以复用已有修订。
     */
    public boolean resumable() {
        return resumable;
    }
}
