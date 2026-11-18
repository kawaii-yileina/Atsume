package com.elaina.search.script.test;

import java.util.List;

/**
 * 沙箱测试报告（A4.1 §9.5 TEST 阶段）
 *
 * @param passed     是否通过
 * @param messages   校验明细（未通过时说明原因）
 * @param itemCountA 关键词 A 的条目数
 * @param itemCountB 关键词 B 的条目数
 * @author elaina
 */
public record TestReport(boolean passed, List<String> messages, int itemCountA, int itemCountB) {

    public static TestReport pass(int countA, int countB) {
        return new TestReport(true, List.of("通过：关键词 A 命中 " + countA + " 条，关键词 B 命中 " + countB + " 条"),
                countA, countB);
    }

    public static TestReport fail(List<String> messages, int countA, int countB) {
        return new TestReport(false, List.copyOf(messages), countA, countB);
    }
}
