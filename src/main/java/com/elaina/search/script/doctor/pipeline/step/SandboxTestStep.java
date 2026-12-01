package com.elaina.search.script.doctor.pipeline.step;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.doctor.pipeline.PipelineContext;
import com.elaina.search.script.doctor.pipeline.engine.PipelineRecorder;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.script.doctor.pipeline.PipelineStep;
import com.elaina.search.script.doctor.pipeline.RequirementKeywords;
import com.elaina.search.script.doctor.pipeline.StepOutcome;
import com.elaina.search.script.doctor.probe.SourceReachabilityProbe;
import com.elaina.search.script.engine.ScriptHttpEvidence;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptDetailTestResult;
import com.elaina.search.script.test.ScriptRunFailureClassifier;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;
import com.elaina.search.utils.text.JsonUtils;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 沙箱实测步骤：用真实关键词执行搜索，并尽量验证详情页和播放页解析。
 *
 * 零结果先换关键词，不立刻判定脚本有问题：按需求关键词 → 脚本 testKeywords →
 * 配置兜底池的顺序尝试，最多执行 10 次、60 秒。
 *
 * 遇到 401/403/429/503 时先复核站点根页面：根页面可达说明是脚本没有做接口回退，
 * 按脚本缺陷允许重写；根页面也失败才按源站不可用或拒绝访问停止。全部执行成功但条目
 * 始终为 0 才判为解析缺陷。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class SandboxTestStep implements PipelineStep {

    /**
     * 单次沙箱实测的关键词尝试上限，控制真实请求次数
     */
    private static final int MAX_KEYWORD_ATTEMPTS = 10;

    /**
     * 单次沙箱实测的时间上限，避免站点变慢时拖住整轮任务
     */
    private static final long TIME_BUDGET_MS = 60_000L;

    private final ScriptProperties properties;

    private final ScriptTestRunner testRunner;

    private final ScriptTestValidator testValidator;

    private final PipelineRecorder recorder;

    private final SourceReachabilityProbe reachabilityProbe;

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
                context.getGeneratedContent(), context.getTask().getRequirement());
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
            FailureCause cause = outcome.cause() == null
                    ? FailureCause.SCRIPT_DEFECT : outcome.cause();
            // 环境类失败不改修订状态，保留当前脚本，避免显示成脚本本身不合格
            if (cause == FailureCause.SCRIPT_DEFECT) {
                recorder.updateRevisionStatus(context.getRevisionId(),
                        ScriptRevisionStatusEnum.TEST_FAILED);
            }
            return StepOutcome.fail(cause, "FAIL", summary, detailJson, report.messages());
        }
        context.setEffectiveExecution(outcome.effective());
        return StepOutcome.pass("PASS", summary, detailJson);
    }

    /**
     * 按候选顺序执行关键词，选出两个“有结果且不同”的结果交给校验器。
     * 遇到源站级错误立即停止，不再继续消耗请求。
     */
    private TestOutcome executeTests(ScriptMeta meta, String scriptName, String content,
                                     String requirement) {
        List<String> candidates = candidateKeywords(meta, requirement);
        List<TestExecution> nonEmpty = new ArrayList<>();
        TestExecution fallbackA = null;
        TestExecution fallbackB = null;
        FailureCause sourceCause = null;
        String sourceMessage = null;
        TestExecution sourceExecution = null;
        // 第一次出现失败证据的执行；后续关键词可能被熔断器直接短路，证据为空
        TestExecution evidenceFailureExecution = null;
        FailureCause internalCause = null;
        String internalMessage = null;
        int successfulExecutions = 0;
        int attempts = 0;
        boolean itemsKeySeen = false;
        boolean normalPageSeen = false;
        long deadline = System.currentTimeMillis() + TIME_BUDGET_MS;

        // 按优先级逐词尝试，但受次数和总时长双重限制，避免站点变慢时拖住整轮任务。
        for (String keyword : candidates) {
            if (attempts >= MAX_KEYWORD_ATTEMPTS || System.currentTimeMillis() > deadline) {
                break;
            }
            attempts++;
            TestExecution execution = testRunner.execute(scriptName, content, keyword);
            if (firstFailedRequest(execution) != null) {
                evidenceFailureExecution = execution;
            }
            // 保留前两次执行作为兜底样本：后面可能凑不齐两个“结果不同”的非空结果。
            if (fallbackA == null) {
                fallbackA = execution;
            } else if (fallbackB == null) {
                fallbackB = execution;
            }
            // 先看 HTTP 证据再看异常：脚本可能把 401/403/429/503 包装成普通失败，
            // 只看异常信息会漏掉源站级问题。
            FailureCause evidenceCause = ScriptRunFailureClassifier.classifyEvidence(execution);
            if (evidenceCause == FailureCause.SOURCE_UNAVAILABLE
                    || evidenceCause == FailureCause.SOURCE_DENIED) {
                sourceCause = evidenceCause;
                sourceMessage = evidenceCause == FailureCause.SOURCE_UNAVAILABLE
                        ? "请求返回 HTTP 429/503" : "请求返回 HTTP 401/403";
                sourceExecution = execution;
                break;
            }
            if (!execution.success()) {
                // 非源站级失败继续换关键词；内部错误直接停，换词也无法恢复。
                FailureCause cause = ScriptRunFailureClassifier.classify(execution);
                if (cause == FailureCause.SOURCE_UNAVAILABLE || cause == FailureCause.SOURCE_DENIED) {
                    sourceCause = cause;
                    sourceMessage = execution.error();
                    sourceExecution = execution;
                    break;
                }
                if (cause == FailureCause.INTERNAL_ERROR) {
                    internalCause = cause;
                    internalMessage = execution.error();
                    break;
                }
                continue;
            }
            successfulExecutions++;
            if (execution.evidence() != null && execution.evidence().looksLikeNormalResponse()) {
                normalPageSeen = true;
            }
            if (execution.result() != null
                    && execution.result().get("items") instanceof List<?>) {
                itemsKeySeen = true;
            }
            // 只收集结果集合不同的执行：校验器需要两组不同数据判断字段稳定性和翻页。
            Set<String> keys = itemKeys(execution);
            if (!keys.isEmpty()) {
                if (nonEmpty.isEmpty()) {
                    nonEmpty.add(execution);
                } else if (nonEmpty.size() == 1 && !keys.equals(itemKeys(nonEmpty.get(0)))) {
                    nonEmpty.add(execution);
                    break;
                }
            }
        }

        if (sourceCause != null && firstFailedRequest(sourceExecution) == null
                && evidenceFailureExecution != null) {
            // 熔断器短路时当前执行没有 HTTP 证据；改用真正收到失败状态的那次执行，
            // 否则失败信息会退化成只有主机、无法定位具体地址。
            sourceExecution = evidenceFailureExecution;
            FailureCause actualCause = ScriptRunFailureClassifier.classifyEvidence(sourceExecution);
            if (actualCause == FailureCause.SOURCE_UNAVAILABLE
                    || actualCause == FailureCause.SOURCE_DENIED) {
                sourceCause = actualCause;
                sourceMessage = actualCause == FailureCause.SOURCE_UNAVAILABLE
                        ? "请求返回 HTTP 429/503" : "请求返回 HTTP 401/403";
            }
        }
        if (sourceCause != null) {
            // 脚本可能因为一个可选接口的 401/403/429/503 就提前停手，证据里只剩失败状态。
            // 先用根页面复核：根页面可达说明站点没有整体故障，问题在脚本的回退逻辑。
            if ((sourceCause == FailureCause.SOURCE_UNAVAILABLE
                    || sourceCause == FailureCause.SOURCE_DENIED)
                    && isSourceReachable(sourceExecution)) {
                ScriptHttpEvidence.Request failed = firstFailedRequest(sourceExecution);
                String host = failed == null ? "目标站点" : failed.host();
                String path = failed == null || StringUtils.isBlank(failed.path())
                        ? "" : " " + requestTarget(failed);
                String status = sourceCause == FailureCause.SOURCE_UNAVAILABLE
                        ? "429/503" : "401/403";
                return new TestOutcome(TestReport.fail(FailureCause.SCRIPT_DEFECT,
                        List.of("站点 " + host + " 首页可访问，但脚本请求的接口" + path
                                + " 返回 " + status
                                + "；应改用公开页面或接口，不能把整站标记为不可用或拒绝访问"),
                        0, 0), null, FailureCause.SCRIPT_DEFECT);
            }
            String message = (sourceCause == FailureCause.SOURCE_UNAVAILABLE
                    ? ScriptRunFailureClassifier.SOURCE_UNAVAILABLE_PREFIX + sourceMessage
                    : sourceMessage) + sourceFailureDetail(sourceExecution);
            return new TestOutcome(TestReport.fail(sourceCause, List.of(message), 0, 0),
                    null, sourceCause);
        }
        if (internalCause != null) {
            return new TestOutcome(TestReport.fail(internalCause,
                    List.of("沙箱执行失败：" + internalMessage), 0, 0), null, internalCause);
        }

        // 优先用非空结果；不足两组时回退到最早两次执行，让校验器给出明确结论。
        TestExecution a = !nonEmpty.isEmpty() ? nonEmpty.get(0) : fallbackA;
        TestExecution b = nonEmpty.size() >= 2 ? nonEmpty.get(1) : fallbackB;
        if (a == null || b == null) {
            return new TestOutcome(TestReport.fail(FailureCause.INCONCLUSIVE,
                    List.of("没有可用关键词完成沙箱实测，已保留当前脚本"), 0, 0), null,
                    FailureCause.INCONCLUSIVE);
        }

        // 搜索层通过后再验证详情页，避免搜索失败时浪费详情请求。
        TestReport report = testValidator.validate(meta, a, b);
        FailureCause cause = report.cause();
        // 多个关键词都执行成功、响应也正常，但条目始终为 0：判为解析缺陷，允许重写一次
        if (!report.passed() && cause == FailureCause.INCONCLUSIVE
                && successfulExecutions >= 2 && itemsKeySeen && normalPageSeen) {
            cause = FailureCause.SCRIPT_DEFECT;
            report = TestReport.fail(cause, report.messages(), report.itemCountA(),
                    report.itemCountB());
        }
        if (report.passed()) {
            DetailOutcome detail = executeDetailTest(meta, scriptName, content,
                    a.success() ? a : b);
            if (!detail.problems().isEmpty()) {
                cause = detail.cause() == null ? FailureCause.SCRIPT_DEFECT : detail.cause();
                report = TestReport.fail(cause, detail.problems(),
                        report.itemCountA(), report.itemCountB());
            }
        }
        return new TestOutcome(report, a.success() ? a : b, cause);
    }

    /**
     * 失败证据里第一个 401/403/429/503 的请求；没有时返回 null。
     */
    /**
     * 源站失败时补上具体请求路径与状态码，避免只有主机级结论、无法定位是哪个页面被限流。
     */
    private String sourceFailureDetail(TestExecution execution) {
        ScriptHttpEvidence.Request failed = firstFailedRequest(execution);
        if (failed == null) {
            return "";
        }
        String target = requestTarget(failed);
        return "；脚本请求 " + (StringUtils.isBlank(target) ? "/" : target)
                + " 返回 HTTP " + failed.status();
    }

    /**
     * 拼接失败请求的路径与脱敏查询串，便于在反馈里区分首页和搜索入口。
     */
    private String requestTarget(ScriptHttpEvidence.Request failed) {
        String path = StringUtils.defaultIfBlank(failed.path(), "/");
        return StringUtils.isBlank(failed.query()) ? path : path + "?" + failed.query();
    }

    private ScriptHttpEvidence.Request firstFailedRequest(TestExecution execution) {
        if (execution == null || execution.evidence() == null) {
            return null;
        }
        for (ScriptHttpEvidence.Request request : execution.evidence().requests()) {
            int status = request.status();
            if (status == 401 || status == 403 || status == 429 || status == 503) {
                return request;
            }
        }
        return null;
    }

    private boolean isSourceReachable(TestExecution execution) {
        ScriptHttpEvidence.Request failed = firstFailedRequest(execution);
        return failed != null && failed.host() != null
                && reachabilityProbe.isReachable(failed.host());
    }

    /**
     * 详情/播放解析测试：用搜索结果的第一条链接跑 detail(url)。
     * 脚本没有实现 detail 时返回 skipped，不当作失败。
     */
    private DetailOutcome executeDetailTest(ScriptMeta meta, String scriptName, String content,
                                            TestExecution searchExecution) {
        String detailUrl = firstDetailUrl(searchExecution);
        if (detailUrl == null) {
            return DetailOutcome.ok();
        }
        ScriptDetailTestResult result = testRunner.executeDetail(scriptName, content, detailUrl);
        if (result == null || result.skipped()) {
            return DetailOutcome.ok();
        }
        TestExecution execution = result.execution();
        if (!execution.success()) {
            FailureCause cause = ScriptRunFailureClassifier.classify(execution);
            return new DetailOutcome(
                    List.of("detail(" + detailUrl + ") 执行失败: " + execution.error()), cause);
        }
        TestReport detailReport = testValidator.validateDetail(meta, execution.result());
        if (!detailReport.passed()) {
            return new DetailOutcome(detailReport.messages(), FailureCause.SCRIPT_DEFECT);
        }
        // 番剧/连续剧：详情返回播放页时，再解析一次第一集，确认能拿到直链。
        String searchType = meta == null ? "" : meta.getSearchType();
        if (!"anime".equals(searchType) && !"drama".equals(searchType)) {
            return DetailOutcome.ok();
        }
        String playUrl = testValidator.firstPlayPageUrl(execution.result());
        if (playUrl == null) {
            return DetailOutcome.ok();
        }
        ScriptDetailTestResult playResult = testRunner.executeDetail(scriptName, content, playUrl);
        if (playResult == null || playResult.skipped()) {
            return DetailOutcome.ok();
        }
        TestExecution playExecution = playResult.execution();
        if (playExecution == null || !playExecution.success()) {
            FailureCause cause = playExecution == null
                    ? FailureCause.INTERNAL_ERROR : ScriptRunFailureClassifier.classify(playExecution);
            return new DetailOutcome(List.of("播放页 " + playUrl + " 解析失败: "
                    + (playExecution == null ? "无结果" : playExecution.error())), cause);
        }
        TestReport playReport = testValidator.validateDetail(meta, playExecution.result());
        if (!playReport.passed()) {
            return new DetailOutcome(playReport.messages().stream()
                    .map(message -> "播放页 " + playUrl + " : " + message)
                    .toList(), FailureCause.SCRIPT_DEFECT);
        }
        if (!testValidator.hasDirectMediaUrl(playExecution.result())) {
            return new DetailOutcome(List.of("播放页 " + playUrl + " 没有解析出 m3u8/mp4 直链"),
                    FailureCause.SCRIPT_DEFECT);
        }
        return DetailOutcome.ok();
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
                if (value != null && StringUtils.isNotBlank(String.valueOf(value))) {
                    return String.valueOf(value).trim();
                }
            }
        }
        return null;
    }

    /**
     * 候选关键词：需求里写出的关键词 → 脚本 testKeywords → 配置兜底池；去重并限制数量
     */
    private List<String> candidateKeywords(ScriptMeta meta, String requirement) {
        List<String> candidates = new ArrayList<>(RequirementKeywords.extract(requirement));
        if (meta != null && meta.getTestKeywords() != null) {
            meta.getTestKeywords().stream()
                    .filter(StringUtils::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        if (properties.getDevTestKeywords() != null) {
            properties.getDevTestKeywords().stream()
                    .filter(StringUtils::isNotBlank).map(String::trim)
                    .forEach(candidates::add);
        }
        List<String> distinct = candidates.stream().distinct().toList();
        if (distinct.isEmpty()) {
            return List.of("test", "sample");
        }
        return distinct.subList(0, Math.min(distinct.size(), MAX_KEYWORD_ATTEMPTS));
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
     * 一次沙箱测试的产物：校验报告、用于后续质量评估的有效执行、失败归因
     */
    private record TestOutcome(TestReport report, TestExecution effective, FailureCause cause) {
    }

    /**
     * 详情测试的问题与归因
     */
    private record DetailOutcome(List<String> problems, FailureCause cause) {

        static DetailOutcome ok() {
            return new DetailOutcome(List.of(), null);
        }
    }
}
