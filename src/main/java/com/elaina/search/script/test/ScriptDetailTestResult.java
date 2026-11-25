package com.elaina.search.script.test;

/**
 * detail(url) 试跑结果。
 *
 * 有些脚本只实现了 search，没有 detail；这种“跳过”不能被当成失败，
 * 否则图库类脚本会被详情测试误杀。
 *
 * @param skipped   脚本没有实现 detail，跳过详情测试
 * @param execution 实际执行结果；skipped=true 时无意义
 * @author elaina
 */
public record ScriptDetailTestResult(boolean skipped, TestExecution execution) {

    public static ScriptDetailTestResult noDetail() {
        return new ScriptDetailTestResult(true, null);
    }

    public static ScriptDetailTestResult done(TestExecution execution) {
        return new ScriptDetailTestResult(false, execution);
    }
}
