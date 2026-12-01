package com.elaina.search.script.test;

import java.util.List;

import com.elaina.search.script.doctor.pipeline.FailureCause;

/**
 * 沙箱测试报告。
 *
 * @param passed     是否通过
 * @param messages   校验明细（未通过时说明原因）
 * @param itemCountA 关键词 A 的条目数
 * @param itemCountB 关键词 B 的条目数
 * @param cause      未通过时的归因；通过时为 null
 * @author elaina
 */
public record TestReport(boolean passed, List<String> messages, int itemCountA, int itemCountB,
                         FailureCause cause) {

    public static TestReport pass(int countA, int countB) {
        return new TestReport(true,
                List.of("通过：关键词 A 命中 " + countA + " 条，关键词 B 命中 " + countB + " 条"),
                countA, countB, null);
    }

    /**
     * 默认按脚本缺陷处理；结构非法、字段缺失等由校验器显式指定归因
     */
    public static TestReport fail(List<String> messages, int countA, int countB) {
        return fail(FailureCause.SCRIPT_DEFECT, messages, countA, countB);
    }

    public static TestReport fail(FailureCause cause, List<String> messages, int countA, int countB) {
        return new TestReport(false, List.copyOf(messages), countA, countB, cause);
    }
}
