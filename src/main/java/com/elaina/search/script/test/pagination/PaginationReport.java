package com.elaina.search.script.test.pagination;

import java.util.List;

/**
 * 分页验收报告（A4.1 分页自检）。
 *
 * 三态语义：
 * - PASS：确实取到第 2 页，且与第 1 页不重复；
 * - FAIL：取到了第 2 页，但明显重复，或 hasNext 与实际内容矛盾；
 * - SKIPPED：找不到能翻页的关键词，或站点本身没有分页，无法验证。
 *
 * messages 带现象交给 AI 作为下一轮反馈；traces 是给用户看的过程记录。
 *
 * @param status            三态结果
 * @param keyword           实际用于验收的关键词
 * @param pages             各页实际条数（每组每页条数一条记录）
 * @param duplicateCount    第 2 页与第 1 页重复的条数（取最差的一组）
 * @param expectedStartIndex 第 2 页本应从第几条开始（仅失败时有意义）
 * @param messages          失败/跳过原因，可直接进入生成反馈
 * @param traces            用户可读的探测过程
 * @author elaina
 */
public record PaginationReport(Status status, String keyword, List<PageSnapshot> pages,
                               int duplicateCount, int expectedStartIndex,
                               List<String> messages, List<String> traces) {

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
                List.of("分页检查通过：第 2 页与第 1 页没有重复"), List.copyOf(traces));
    }

    public static PaginationReport fail(String keyword, List<PageSnapshot> pages,
                                        int duplicateCount, int expectedStartIndex,
                                        List<String> messages, List<String> traces) {
        return new PaginationReport(Status.FAIL, keyword, List.copyOf(pages), duplicateCount,
                expectedStartIndex, List.copyOf(messages), List.copyOf(traces));
    }

    public static PaginationReport skipped(List<String> messages, List<String> traces) {
        return new PaginationReport(Status.SKIPPED, "", List.of(), 0, 0,
                List.copyOf(messages), List.copyOf(traces));
    }

    public boolean passed() {
        return status == Status.PASS;
    }

    public boolean skipped() {
        return status == Status.SKIPPED;
    }
}
