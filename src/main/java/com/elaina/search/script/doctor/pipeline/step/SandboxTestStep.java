package com.elaina.search.script.doctor.pipeline.step;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.PipelineText;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptDetailTestResult;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;
import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 沙箱实测步骤：用真实关键词执行搜索，并尽量验证详情页和播放页解析。
 *
 * 搜索通过不代表剧集/资源可用；详情和播放这一段经常是“列表能搜到、点进去不能用”的根因，
 * 所以搜索通过后还要用第一条结果继续探测。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class SandboxTestStep implements PipelineStep {

    /**
     * 沙箱实测候选关键词上限：控制单次任务的关键词尝试次数（每次都会真实执行脚本）
     */
    private static final int MAX_TEST_KEYWORD_CANDIDATES = 6;

    private final ScriptProperties properties;

    private final ScriptTestRunner testRunner;

    private final ScriptTestValidator testValidator;

    private final PipelineRecorder recorder;

    @Override
    public String id() {
        return ScriptPipelineNodeId.TEST.getName();
    }

    @Override
    public String displayName() {
        return "沙箱实测";
    }

    @Override
    public String runningSummary(PipelineContext context) {
        return "正在用真实关键词试运行";
    }

    @Override
    public StepOutcome execute(PipelineContext context) {
        TestOutcome outcome = executeTests(context.getMeta(), context.getScriptName(),
                context.getGeneratedContent());
        TestReport report = outcome.report();
        String detailJson = JsonUtils.toJson(report);
        recorder.patchRevision(context.getRevisionId(), revision -> {
            revision.setTestStatus(report.passed() ? "PASS" : "FAIL");
            revision.setTestJson(detailJson);
        });

        String summary = report.passed()
                ? (report.messages().isEmpty() ? "试运行通过" : report.messages().get(0))
                : PipelineText.firstLine(report.messages());
        if (!report.passed()) {
            recorder.updateRevisionStatus(context.getRevisionId(), ScriptRevisionStatusEnum.TEST_FAILED);
            return StepOutcome.fail("FAIL", summary, detailJson, report.messages());
        }
        context.setEffectiveExecution(outcome.effective());
        return StepOutcome.pass("PASS", summary, detailJson);
    }

    /**
     * 沙箱实测：优先用脚本 meta.testKeywords（站点适配），按候选顺序执行，选取两个“有结果且不同”的
     * 关键词交给校验器；若都无结果，则用前两个候选让校验器给出明确失败原因。
     */
    private TestOutcome executeTests(ScriptMeta meta, String scriptName, String content) {
        List<String> candidates = candidateKeywords(meta);
        List<TestExecution> nonEmpty = new ArrayList<>();
        TestExecution fallbackA = null;
        TestExecution fallbackB = null;
        for (String keyword : candidates) {
            TestExecution execution = testRunner.execute(scriptName, content, keyword);
            if (fallbackA == null) {
                fallbackA = execution;
            } else if (fallbackB == null) {
                fallbackB = execution;
            }
            if (execution.success() && !itemKeys(execution).isEmpty()) {
                if (nonEmpty.isEmpty()) {
                    nonEmpty.add(execution);
                } else if (nonEmpty.size() == 1 && !itemKeys(execution).equals(itemKeys(nonEmpty.get(0)))) {
                    nonEmpty.add(execution);
                    break;
                }
            }
        }
        TestExecution a = !nonEmpty.isEmpty() ? nonEmpty.get(0) : fallbackA;
        TestExecution b = nonEmpty.size() >= 2 ? nonEmpty.get(1) : fallbackB;
        if (a == null) {
            a = testRunner.execute(scriptName, content, candidates.get(0));
        }
        if (b == null) {
            b = testRunner.execute(scriptName, content,
                    candidates.size() > 1 ? candidates.get(1) : candidates.get(0));
        }
        TestReport report = testValidator.validate(meta, a, b);
        if (report.passed()) {
            List<String> detailProblems = executeDetailTest(meta, scriptName, content,
                    a.success() ? a : b);
            if (!detailProblems.isEmpty()) {
                report = TestReport.fail(detailProblems, report.itemCountA(), report.itemCountB());
            }
        }
        return new TestOutcome(report, a.success() ? a : b);
    }

    /**
     * 详情/播放解析测试：用搜索结果的第一条链接跑 detail(url)。
     *
     * 搜索通过不代表剧集/资源可用；AGE 这次坏的就是 detail/play 这一段。
     * 脚本没有实现 detail 时 runner 返回 skipped，不当作失败。
     */
    private List<String> executeDetailTest(ScriptMeta meta, String scriptName, String content,
                                           TestExecution searchExecution) {
        String detailUrl = firstDetailUrl(searchExecution);
        if (detailUrl == null) {
            return List.of();
        }
        ScriptDetailTestResult result = testRunner.executeDetail(scriptName, content, detailUrl);
        if (result == null || result.skipped()) {
            return List.of();
        }
        TestExecution execution = result.execution();
        if (!execution.success()) {
            return List.of("detail(" + detailUrl + ") 执行失败: " + execution.error());
        }
        TestReport detailReport = testValidator.validateDetail(meta, execution.result());
        if (!detailReport.passed()) {
            return detailReport.messages();
        }
        // 番剧/连续剧：详情返回播放页时，再解析一次第一集，确认能拿到直链。
        // 这一步正好覆盖 AGE 这类“详情给播放页，点播时才解析”的脚本。
        String searchType = meta == null ? "" : meta.getSearchType();
        if (!"anime".equals(searchType) && !"drama".equals(searchType)) {
            return List.of();
        }
        String playUrl = testValidator.firstPlayPageUrl(execution.result());
        if (playUrl == null) {
            return List.of();
        }
        ScriptDetailTestResult playResult = testRunner.executeDetail(scriptName, content, playUrl);
        if (playResult == null || playResult.skipped()) {
            return List.of();
        }
        TestExecution playExecution = playResult.execution();
        if (playExecution == null || !playExecution.success()) {
            return List.of("播放页 " + playUrl + " 解析失败: "
                    + (playExecution == null ? "无结果" : playExecution.error()));
        }
        TestReport playReport = testValidator.validateDetail(meta, playExecution.result());
        if (!playReport.passed()) {
            return playReport.messages().stream()
                    .map(message -> "播放页 " + playUrl + " : " + message)
                    .toList();
        }
        if (!testValidator.hasDirectMediaUrl(playExecution.result())) {
            return List.of("播放页 " + playUrl + " 没有解析出 m3u8/mp4 直链");
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private String firstDetailUrl(TestExecution execution) {
        if (execution == null || !execution.success() || execution.result() == null) {
            return null;
        }
        Object raw = execution.result().get("items");
        if (!(raw instanceof List<?> items)) {
            return null;
        }
        for (Object element : items) {
            if (!(element instanceof Map<?, ?> map)) {
                continue;
            }
            for (String key : List.of("detailUrl", "url", "sourceUrl")) {
                Object value = map.get(key);
                if (value != null && StrUtil.isNotBlank(String.valueOf(value))) {
                    return String.valueOf(value).trim();
                }
            }
        }
        return null;
    }

    /**
     * 候选关键词：脚本声明的 testKeywords 优先，其后拼接配置兜底池；去重并限制数量以控制沙箱执行次数
     */
    private List<String> candidateKeywords(ScriptMeta meta) {
        List<String> candidates = new ArrayList<>();
        if (meta != null && meta.getTestKeywords() != null) {
            meta.getTestKeywords().stream()
                    .filter(StrUtil::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        if (properties.getDevTestKeywords() != null) {
            properties.getDevTestKeywords().stream()
                    .filter(StrUtil::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        List<String> distinct = candidates.stream().distinct().toList();
        if (distinct.size() < 2) {
            return List.of("test", "sample");
        }
        int limit = Math.min(distinct.size(), MAX_TEST_KEYWORD_CANDIDATES);
        return distinct.subList(0, limit);
    }

    /**
     * 提取条目 URL 集合（用于判断两个关键词结果是否不同）
     */
    private Set<String> itemKeys(TestExecution execution) {
        Object raw = execution.result() == null ? null : execution.result().get("items");
        if (!(raw instanceof List<?> list)) {
            return Set.of();
        }
        Set<String> keys = new LinkedHashSet<>();
        for (Object element : list) {
            if (element instanceof Map<?, ?> map) {
                Object url = map.get("url");
                if (url == null) {
                    url = map.get("thumbUrl");
                }
                if (url != null) {
                    keys.add(String.valueOf(url));
                }
            }
        }
        return keys;
    }

    /**
     * 一次沙箱测试的产物：校验报告 + 用于后续质量评估的有效执行
     */
    private record TestOutcome(TestReport report, TestExecution effective) {
    }
}
