package com.elaina.search.script.test.pagination;

import java.util.List;

import com.elaina.search.script.doctor.pipeline.FailureCause;

/**
 * 分页验收报告。
 *
 * 三态语义：PASS 取到第 2 页且不重复；FAIL 翻页逻辑错误或执行失败；
 * SKIPPED 找不到能翻页的关键词。FAIL 时 {@code cause} 说明是脚本问题还是源站问题。
 *
 * @param status             三态结果
 * @param keyword            实际用于验收的关键词
 * @param pages              各页实际条数（每组每页条数一条记录）
 * @param duplicateCount     第 2 页与第 1 页重复的条数（取最差的一组）
 * @param expectedStartIndex 第 2 页本应从第几条开始（仅失败时有意义）
 * @param messages           失败/跳过原因，可直接进入生成反馈
 * @param traces             用户可读的探测过程
 * @param cause              失败归因；通过或跳过时为 null
 * @author elaina
 */
public record PaginationReport(Status status, String keyword, List<PageSnapshot> pages,
                               int duplicateCount, int expectedStartIndex,
                               List<String> messages, List<String> traces,
                               FailureCause cause) {

    /**
     * 分页验收结果状态
     */
    public enum Status {
        PASS,
        FAIL,
        SKIPPED
    }

    /**
     * 一页的实际抓取结果
     *
     * @param pageSize 本次调用方要求的每页条数
     * @param page     页码（从 1 开始）
     * @param count    脚本实际返回的条目数
     */
    public record PageSnapshot(int pageSize, int page, int count) {
    }

    public static PaginationReport pass(String keyword, List<PageSnapshot> pages,
                                        List<String> traces) {
        return new PaginationReport(Status.PASS, keyword, List.copyOf(pages), 0, 0,
                List.of("分页检查通过：第 2 页与第 1 页没有重复"), List.copyOf(traces), null);
    }

    public static PaginationReport fail(String keyword, List<PageSnapshot> pages,
                                        int duplicateCount, int expectedStartIndex,
                                        List<String> messages, List<String> traces) {
        return fail(FailureCause.SCRIPT_DEFECT, keyword, pages, duplicateCount,
                expectedStartIndex, messages, traces);
    }

    public static PaginationReport fail(FailureCause cause, String keyword,
                                        List<PageSnapshot> pages, int duplicateCount,
                                        int expectedStartIndex, List<String> messages,
                                        List<String> traces) {
        return new PaginationReport(Status.FAIL, keyword, List.copyOf(pages), duplicateCount,
                expectedStartIndex, List.copyOf(messages), List.copyOf(traces), cause);
    }

    public static PaginationReport skipped(List<String> messages, List<String> traces) {
        return new PaginationReport(Status.SKIPPED, "", List.of(), 0, 0,
                List.copyOf(messages), List.copyOf(traces), null);
    }

    public boolean passed() {
        return status == Status.PASS;
    }

    public boolean skipped() {
        return status == Status.SKIPPED;
    }
}
