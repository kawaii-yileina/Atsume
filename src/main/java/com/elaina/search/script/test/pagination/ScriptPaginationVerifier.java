package com.elaina.search.script.test.pagination;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptRunFailureClassifier;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.TestExecution;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 分页自检：用脚本自己的 search(page) 抓第 1、2 页，判断翻页是否真的换了内容。
 *
 * 设计要点：
 * - 不依赖“下一页 / Load more / 加载更多”等可见文案，站点语言和皮肤变化不影响判定；
 * - 只做集合比较，不断言条目顺序，会重新排序的站点不会被误判；
 * - 第 1 页数据不足以证明存在第 2 页时直接 SKIPPED，不能把“数据本来就少”当成脚本坏了；
 * - 用两组每页条数验收，防止脚本把站点固定的 24 条写死；
 * - 判定只看脚本返回的条目，不读 HTML，因此与站点渲染方式无关。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptPaginationVerifier {

    /**
     * 验收用的两组每页条数：一组对齐客户端常见值 20，一组故意不同以抓硬编码。
     *
     * 生成指令直接引用这里，避免提示词和验收逻辑各写一套数字后漂移。
     */
    public static final List<Integer> VERIFICATION_PAGE_SIZES = List.of(20, 12);

    /**
     * 主验收每页条数，与客户端默认一致
     */
    private static final int PRIMARY_PAGE_SIZE = VERIFICATION_PAGE_SIZES.get(0);

    /**
     * 候选关键词上限：控制单次任务真实请求次数
     */
    private static final int MAX_KEYWORDS = 5;

    /**
     * 单次验收最多执行脚本的次数（含探测和两组验收）
     */
    private static final int MAX_EXECUTIONS = 14;

    /**
     * 允许的置顶/推广重复条数；超过即认为翻页没有生效
     */
    private static final int ALLOWED_DUPLICATES = 1;

    private final ScriptTestRunner testRunner;

    private final ScriptProperties properties;

    /**
     * 执行分页验收。
     *
     * @param meta         脚本元数据（取 testKeywords）
     * @param scriptName   脚本名（仅用于错误信息）
     * @param content      脚本全文
     * @param userKeywords 用户真实用过的关键词，优先级最高
     */
    public PaginationReport verify(ScriptMeta meta, String scriptName, String content,
                                   List<String> userKeywords) {
        return verify(meta, scriptName, content, userKeywords, testRunner);
    }

    /**
     * 使用指定执行器执行分页验收。
     *
     * 生成 Agent 传入使用独立熔断器的执行器，避免试跑把站点打到限流后影响正式 TEST。
     */
    public PaginationReport verify(ScriptMeta meta, String scriptName, String content,
                                   List<String> userKeywords, ScriptTestRunner runner) {
        List<String> traces = new ArrayList<>();
        List<String> candidates = candidateKeywords(meta, userKeywords);
        int[] budget = {MAX_EXECUTIONS};

        PaginationReport probeFailure = null;
        // 探测阶段只负责找“能翻页”的关键词和明显的 hasNext 矛盾；
        // 重复、缺条、偏移计算交给 strictCheck 用两组 pageSize 复测。
        for (int index = 0; index < candidates.size() && index < MAX_KEYWORDS; index++) {
            if (budget[0] <= 0) {
                break;
            }
            String keyword = candidates.get(index);
            TestExecution page1 = fetch(runner, scriptName, content, keyword, 1, PRIMARY_PAGE_SIZE, budget);
            if (!page1.success()) {
                FailureCause cause = ScriptRunFailureClassifier.classify(page1);
                if (cause == FailureCause.SOURCE_UNAVAILABLE || cause == FailureCause.SOURCE_DENIED) {
                    traces.add("用「" + keyword + "」探测失败：" + page1.error());
                    return PaginationReport.fail(cause, keyword, List.of(), 0, 0,
                            List.of(ScriptRunFailureClassifier.SOURCE_UNAVAILABLE_PREFIX
                                    + page1.error()), traces);
                }
                traces.add("用「" + keyword + "」探测失败：" + page1.error());
                continue;
            }
            List<String> keys1 = itemKeys(page1);
            if (keys1.isEmpty()) {
                traces.add("用「" + keyword + "」没有搜到条目，换下一个关键词");
                // 从第 1 页条目里提取标签/作者/分类，补充候选词（最多补两个）
                appendDerivedKeywords(page1, candidates);
                continue;
            }
            Boolean hasNext = resultFlag(page1, "hasNext");
            boolean fullPage = keys1.size() >= PRIMARY_PAGE_SIZE;
            appendDerivedKeywords(page1, candidates);
            traces.add("用「" + keyword + "」找到 " + keys1.size() + " 条"
                    + (Boolean.TRUE.equals(hasNext) || fullPage ? "，尝试第 2 页" : "，只有一页"));

            // 证据门槛：hasNext=false 且不满一页，视为单页关键词，不进入严格验收
            if (!Boolean.TRUE.equals(hasNext) && !fullPage) {
                continue;
            }

            TestExecution page2 = fetch(runner, scriptName, content, keyword, 2, PRIMARY_PAGE_SIZE, budget);
            if (!page2.success()) {
                FailureCause cause = ScriptRunFailureClassifier.classify(page2);
                if (cause == FailureCause.SOURCE_UNAVAILABLE || cause == FailureCause.SOURCE_DENIED) {
                    traces.add("用「" + keyword + "」抓第 2 页失败：" + page2.error());
                    return PaginationReport.fail(cause, keyword, List.of(), 0, 0,
                            List.of(ScriptRunFailureClassifier.SOURCE_UNAVAILABLE_PREFIX
                                    + page2.error()), traces);
                }
                // 脚本侧问题留给严格验收给出具体现象，不在探测阶段直接判失败
                traces.add("用「" + keyword + "」抓第 2 页失败，换下一个关键词");
                continue;
            }
            List<String> keys2 = itemKeys(page2);
            if (keys2.isEmpty()) {
                if (Boolean.TRUE.equals(hasNext)) {
                    probeFailure = PaginationReport.fail(keyword,
                            List.of(new PaginationReport.PageSnapshot(PRIMARY_PAGE_SIZE, 1, keys1.size()),
                                    new PaginationReport.PageSnapshot(PRIMARY_PAGE_SIZE, 2, 0)),
                            0, 0,
                            List.of("第 1 页声明还有下一页，但第 2 页是空的；末页时 hasNext 必须为 false。"),
                            traces);
                } else {
                    traces.add("用「" + keyword + "」第 2 页没有内容，按单页处理");
                }
                continue;
            }
            if (Boolean.FALSE.equals(hasNext)) {
                probeFailure = PaginationReport.fail(keyword,
                        List.of(new PaginationReport.PageSnapshot(PRIMARY_PAGE_SIZE, 1, keys1.size()),
                                new PaginationReport.PageSnapshot(PRIMARY_PAGE_SIZE, 2, keys2.size())),
                        0, 0,
                        List.of("第 1 页声明已经到末页，但第 2 页仍然有 " + keys2.size()
                                + " 条；还有下一页时 hasNext 不能为 false。"),
                        traces);
                continue;
            }
            return strictCheck(runner, scriptName, content, keyword, page1, page2, traces, budget);
        }

        if (probeFailure != null) {
            return probeFailure;
        }
        String reason = budget[0] <= 0
                ? "分页验收的请求次数已用完，仍没有找到能翻页的关键词"
                : "试过的关键词都只有一页，无法判断翻页是否正常";
        return PaginationReport.skipped(List.of(reason + "，已标记为“分页未验证”。"), traces);
    }

    /**
     * 严格验收：同一关键词跑两组每页条数，检查重复、缺条与 hasNext。
     *
     * 站点通常固定返回一批条数，脚本必须按调用方传入的 pageSize 计算偏移；
     * 只跑一组无法发现“按站点固定条数写死偏移”的问题。
     */
    private PaginationReport strictCheck(ScriptTestRunner runner, String scriptName, String content,
                                         String keyword,
                                         TestExecution primaryPage1, TestExecution primaryPage2,
                                         List<String> traces, int[] budget) {
        List<PaginationReport.PageSnapshot> snapshots = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        int maxDuplicate = 0;
        int expectedStartIndex = 0;
        boolean failed = false;
        FailureCause failureCause = FailureCause.SCRIPT_DEFECT;

        for (int pageSize : VERIFICATION_PAGE_SIZES) {
            TestExecution page1 = pageSize == PRIMARY_PAGE_SIZE
                    ? primaryPage1
                    : fetch(runner, scriptName, content, keyword, 1, pageSize, budget);
            TestExecution page2 = pageSize == PRIMARY_PAGE_SIZE
                    ? primaryPage2
                    : fetch(runner, scriptName, content, keyword, 2, pageSize, budget);
            if (!page1.success() || !page2.success()) {
                failed = true;
                failureCause = ScriptRunFailureClassifier.combine(
                        ScriptRunFailureClassifier.classify(page1),
                        ScriptRunFailureClassifier.classify(page2));
                messages.add("每页 " + pageSize + " 条时执行失败："
                        + StringUtils.defaultIfBlank(!page1.success() ? page1.error() : page2.error(),
                        "脚本没有返回结果"));
                break;
            }
            List<String> raw1 = itemKeys(page1);
            List<String> raw2 = itemKeys(page2);
            snapshots.add(new PaginationReport.PageSnapshot(pageSize, 1, raw1.size()));
            snapshots.add(new PaginationReport.PageSnapshot(pageSize, 2, raw2.size()));
            if (raw2.isEmpty()) {
                failed = true;
                messages.add("每页 " + pageSize + " 条时第 2 页没有内容；如果第 1 页还有下一页，"
                        + "说明翻页参数没有被正确处理。");
                continue;
            }

            // 后端会把脚本返回的条目裁到调用方要的条数，所以只比较“调用方实际会展示”的那部分，
            // 否则站点固定返回 24 条、调用方要 20 条时会把正常的第 2 页误判成重复。
            List<String> shown1 = head(raw1, pageSize);
            List<String> shown2 = head(raw2, pageSize);
            int duplicate = overlap(shown1, shown2);
            if (duplicate > ALLOWED_DUPLICATES) {
                failed = true;
                maxDuplicate = Math.max(maxDuplicate, duplicate);
                if (expectedStartIndex == 0) {
                    expectedStartIndex = pageSize + 1;
                }
                messages.add("每页 " + pageSize + " 条时：第 1 页 " + raw1.size()
                        + " 条，第 2 页 " + raw2.size() + " 条，其中 " + duplicate
                        + " 条与第 1 页相同；第 2 页应从第 " + (pageSize + 1) + " 条开始。");
                continue;
            }

            // 缺条判定：只有当第 1 页返回的条数多于调用方每页条数时才可判断。
            // 正常脚本按调用方条数偏移，第 2 页必然包含第 1 页多返回的尾部条目；
            // 若两页完全不重叠，说明中间有一段被跳过了（例如写死站点每页 24 条）。
            // 只比较集合，不要求尾部条目排在固定位置，避免顺序不稳定的站点误杀。
            if (raw1.size() > pageSize && overlap(raw1, raw2) == 0) {
                failed = true;
                if (expectedStartIndex == 0) {
                    expectedStartIndex = pageSize + 1;
                }
                messages.add("每页 " + pageSize + " 条时：第 1 页返回 " + raw1.size()
                        + " 条，第 2 页却直接跳过了第 " + (pageSize + 1) + "–" + raw1.size()
                        + " 条，这些条目不会出现在任何一页。");
            }
        }

        if (failed) {
            log.debug("pagination check failed, keyword={}, messages={}", keyword, messages);
            return PaginationReport.fail(failureCause, keyword, snapshots, maxDuplicate,
                    expectedStartIndex, messages.stream().distinct().toList(), traces);
        }
        return PaginationReport.pass(keyword, snapshots, traces);
    }

    private TestExecution fetch(ScriptTestRunner runner, String scriptName, String content,
                                String keyword, int page, int pageSize, int[] budget) {
        if (budget[0] <= 0) {
            return new TestExecution(false, Map.of(), "分页验收请求次数已用完", 0L);
        }
        budget[0]--;
        // 与线上调用保持一致：每页条数由调用方通过 opts.filters.pageSize 传入
        Map<String, Object> opts = Map.of("filters", Map.of("pageSize", pageSize));
        return runner.execute(scriptName, content, keyword, page, opts);
    }

    /**
     * 候选关键词：用户真实关键词 → 脚本 testKeywords → 配置兜底池。
     * 页面里提取的标签会在探测过程中补充进来。
     */
    private List<String> candidateKeywords(ScriptMeta meta, List<String> userKeywords) {
        List<String> candidates = new ArrayList<>();
        if (userKeywords != null) {
            userKeywords.stream().filter(StringUtils::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        if (meta != null && meta.getTestKeywords() != null) {
            meta.getTestKeywords().stream().filter(StringUtils::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        if (properties.getDevTestKeywords() != null) {
            properties.getDevTestKeywords().stream().filter(StringUtils::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        List<String> distinct = candidates.stream().distinct().toList();
        if (distinct.isEmpty()) {
            return List.of("test", "sample");
        }
        return new ArrayList<>(distinct);
    }

    /**
     * 从第 1 页条目里提取标签/作者/分类作为新的候选关键词。
     * 只补少量、只补字符串，避免把嵌套对象拼成无意义关键词。
     */
    @SuppressWarnings("unchecked")
    private void appendDerivedKeywords(TestExecution page1, List<String> candidates) {
        if (candidates.size() >= MAX_KEYWORDS + 2) {
            return;
        }
        Object raw = page1.result() == null ? null : page1.result().get("items");
        if (!(raw instanceof List<?> items)) {
            return;
        }
        Set<String> additions = new LinkedHashSet<>();
        for (Object element : items) {
            if (!(element instanceof Map<?, ?> map) || additions.size() >= 2) {
                break;
            }
            for (String field : List.of("tag", "author", "category")) {
                Object value = map.get(field);
                if (value instanceof String text && StringUtils.isNotBlank(text) && text.length() <= 40) {
                    additions.add(text.trim());
                }
            }
        }
        for (String addition : additions) {
            if (!candidates.contains(addition)) {
                candidates.add(addition);
            }
        }
    }

    private List<String> itemKeys(TestExecution execution) {
        Object raw = execution.result() == null ? null : execution.result().get("items");
        if (!(raw instanceof List<?> items)) {
            return List.of();
        }
        List<String> keys = new ArrayList<>();
        for (Object element : items) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            String key = null;
            for (String field : List.of("detailUrl", "url", "sourceUrl", "thumbUrl")) {
                Object value = map.get(field);
                if (value instanceof String text && StringUtils.isNotBlank(text)) {
                    key = text.trim();
                    break;
                }
            }
            if (key == null) {
                Object title = map.get("title");
                if (title instanceof String text && StringUtils.isNotBlank(text)) {
                    key = "title:" + text.trim();
                }
            }
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    private Boolean resultFlag(TestExecution execution, String field) {
        Object raw = execution.result() == null ? null : execution.result().get(field);
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof String text) {
            return "true".equalsIgnoreCase(text.trim());
        }
        return null;
    }

    private List<String> head(List<String> values, int limit) {
        return values.size() <= limit ? values : values.subList(0, limit);
    }

    private int overlap(List<String> first, List<String> second) {
        Set<String> sample = new LinkedHashSet<>(first);
        int count = 0;
        for (String item : second) {
            if (sample.contains(item)) {
                count++;
            }
        }
        return count;
    }
}
