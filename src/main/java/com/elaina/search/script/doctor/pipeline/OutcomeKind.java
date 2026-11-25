package com.elaina.search.script.doctor.pipeline;

/**
 * 步骤结果的“种类”，工作流图靠它决定下一步走哪条边。
 *
 * 为什么单独定义这个枚举：
 * 引擎只认“种类”，不认具体的实现类。以后新增一种步骤结果（例如“部分成功”），
 * 只要在枚举里补一项、再在配置里给每种节点声明对应去向，引擎代码一行都不用改。
 * 这就是开闭原则里“对扩展开放、对修改关闭”的落点。
 *
 * @author elaina
 */
public enum OutcomeKind {

    /**
     * 步骤通过，正常继续
     */
    PASS("通过"),

    /**
     * 步骤主动跳过，例如目标站点没有分页、无法验证
     */
    SKIP("跳过"),

    /**
     * 步骤的前置条件不满足，压根没有执行。
     * 和 SKIP 分开是因为两者意思不同：SKIP 是“做了，但做不了”，这个是“不需要做”。
     */
    NOT_APPLICABLE("条件不满足"),

    /**
     * 业务检查没通过，可以带着反馈重新生成
     */
    FAIL("未通过"),

    /**
     * 无法通过重试恢复的失败，例如生成模型不可用
     */
    TERMINAL_FAIL("无法恢复的失败"),

    /**
     * 用户取消，或者这次运行已经被更新的运行取代
     */
    ABORTED("已中止"),

    /**
     * 步骤自己决定跳到图里的另一个节点
     */
    BRANCH("跳转");

    private final String displayName;

    OutcomeKind(String displayName) {
        this.displayName = displayName;
    }

    /**
     * 中文展示名，只用于错误信息和日志，不落库
     */
    public String displayName() {
        return displayName;
    }
}
