package com.elaina.search.script.test;

import java.util.Locale;

import com.elaina.search.script.doctor.pipeline.FailureCause;
import com.elaina.search.script.engine.ScriptHttpEvidence;

/**
 * 根据沙箱执行结果判断失败归因。
 *
 * 只看稳定的异常信息特征和 HTTP 证据，不读取站点特定内容：
 * 脚本自身的编译/结构问题归脚本缺陷；网络、限流、验证页归源站问题；
 * 同一执行里如果已经有 2xx 响应，429/503 只代表某个接口不可用，不据此判整站故障。
 * 无法判断时归“证据不足”，让任务停下而不是盲目重写。
 *
 * @author elaina
 */
public final class ScriptRunFailureClassifier {

    /**
     * 源站不可用的统一文案前缀，时间线和报告共用
     */
    public static final String SOURCE_UNAVAILABLE_PREFIX = "源站暂时无法访问：";

    /**
     * 明确由脚本自身导致的失败特征
     */
    private static final String[] SCRIPT_DEFECT_MARKERS = {
            "编译失败", "缺少可执行的", "必须返回对象", "语句数超限", "运行错误",
            "脚本执行失败", "未返回结果", "请求体超过上限", "响应超过上限",
            "响应类型不受支持", "域名不在白名单", "内网或保留地址"
    };

    /**
     * 源站拒绝访问的特征
     */
    private static final String[] SOURCE_DENIED_MARKERS = {
            "http 401", "http 403", "拒绝访问", "需要登录"
    };

    /**
     * 源站暂时不可用的特征
     */
    private static final String[] SOURCE_UNAVAILABLE_MARKERS = {
            "http 429", "http 503", "429/503", "已暂停", "限流", "过于频繁",
            "请求失败", "连接失败", "连接重置", "connection reset",
            "connection refused", "broken pipe", "unknown host", "timed out"
    };

    /**
     * 内部错误特征
     */
    private static final String[] INTERNAL_ERROR_MARKERS = {
            "队列已满", "被中断", "interrupted"
    };

    /**
     * 脚本执行超时：需要结合 HTTP 证据判断是源站慢还是脚本自身卡住
     */
    private static final String SCRIPT_TIMEOUT_MARKER = "脚本执行超时";

    private ScriptRunFailureClassifier() {
    }

    /**
     * 判断一次失败执行的归因；执行成功时返回 null
     */
    public static FailureCause classify(TestExecution execution) {
        if (execution == null) {
            return FailureCause.INTERNAL_ERROR;
        }
        FailureCause evidenceCause = classifyEvidence(execution);
        if (evidenceCause != null) {
            return evidenceCause;
        }
        if (execution.success()) {
            return null;
        }
        String message = execution.error() == null
                ? "" : execution.error().toLowerCase(Locale.ROOT);
        if (message.contains(SCRIPT_TIMEOUT_MARKER)) {
            return classifyTimeout(execution);
        }
        if (containsAny(message, INTERNAL_ERROR_MARKERS)) {
            return FailureCause.INTERNAL_ERROR;
        }
        // 源站特征优先：脚本把 503/超时包装成自己的异常时，仍然应该归到源站
        if (containsAny(message, SOURCE_DENIED_MARKERS)) {
            return FailureCause.SOURCE_DENIED;
        }
        if (containsAny(message, SOURCE_UNAVAILABLE_MARKERS)) {
            return FailureCause.SOURCE_UNAVAILABLE;
        }
        if (containsAny(message, SCRIPT_DEFECT_MARKERS)) {
            return FailureCause.SCRIPT_DEFECT;
        }
        return FailureCause.INCONCLUSIVE;
    }

    /**
     * 脚本执行超时：
     * 有网络失败或 429/503 归源站；能正常拿到页面仍超时，说明脚本自身太慢或死循环；
     * 没有任何请求证据时归证据不足。
     */
    private static FailureCause classifyTimeout(TestExecution execution) {
        ScriptHttpEvidence evidence = execution.evidence();
        if (evidence == null) {
            return FailureCause.INCONCLUSIVE;
        }
        if (evidence.networkFailureCount() > 0) {
            return FailureCause.SOURCE_UNAVAILABLE;
        }
        if (evidence.hasSuccessStatus()) {
            return FailureCause.SCRIPT_DEFECT;
        }
        return FailureCause.INCONCLUSIVE;
    }

    /**
     * 脚本可能吞掉状态码后返回空结果，证据里有 429/503/401/403 时优先按源站问题处理。
     *
     * 401/403/429/503 只代表对应地址不可用。如果同一次执行里已经有 2xx 响应，说明站点本身可达，
     * 不能据此判定整站不可用或拒绝访问；这种情况交给后续的零结果和结构校验决定是否为脚本缺陷。
     */
    public static FailureCause classifyEvidence(TestExecution execution) {
        if (execution.evidence() == null) {
            return null;
        }
        boolean throttled = execution.evidence().hasStatus(429)
                || execution.evidence().hasStatus(503);
        if (throttled) {
            if (execution.evidence().hasSuccessStatus()) {
                return null;
            }
            return FailureCause.SOURCE_UNAVAILABLE;
        }
        if (execution.evidence().hasStatus(401) || execution.evidence().hasStatus(403)) {
            if (execution.evidence().hasSuccessStatus()) {
                return null;
            }
            return FailureCause.SOURCE_DENIED;
        }
        return null;
    }

    /**
     * 按错误信息判断归因
     */
    public static FailureCause classify(String error) {
        String message = error == null ? "" : error.toLowerCase(Locale.ROOT);
        if (message.contains(SCRIPT_TIMEOUT_MARKER)) {
            return FailureCause.INCONCLUSIVE;
        }
        if (containsAny(message, INTERNAL_ERROR_MARKERS)) {
            return FailureCause.INTERNAL_ERROR;
        }
        if (containsAny(message, SOURCE_DENIED_MARKERS)) {
            return FailureCause.SOURCE_DENIED;
        }
        if (containsAny(message, SOURCE_UNAVAILABLE_MARKERS)) {
            return FailureCause.SOURCE_UNAVAILABLE;
        }
        if (containsAny(message, SCRIPT_DEFECT_MARKERS)) {
            return FailureCause.SCRIPT_DEFECT;
        }
        return FailureCause.INCONCLUSIVE;
    }

    /**
     * 合并两次执行的归因：源站问题优先，其次脚本缺陷，最后证据不足
     */
    public static FailureCause combine(FailureCause first, FailureCause second) {
        FailureCause merged = highestPriority(first, second);
        return merged == null ? FailureCause.INCONCLUSIVE : merged;
    }

    private static FailureCause highestPriority(FailureCause first, FailureCause second) {
        FailureCause best = null;
        for (FailureCause candidate : new FailureCause[]{first, second}) {
            if (candidate == null) {
                continue;
            }
            if (best == null || priority(candidate) < priority(best)) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 归因优先级：数值越小越优先。
     *
     * 源站问题排在最前，避免某个关键词的源站失败被另一个关键词的脚本失败覆盖，
     * 导致任务误判为脚本缺陷并做无谓重写。
     */
    private static int priority(FailureCause cause) {
        return switch (cause) {
            case SOURCE_UNAVAILABLE -> 0;
            case SOURCE_DENIED -> 1;
            case INTERNAL_ERROR -> 2;
            case MODEL_UNAVAILABLE, MODEL_OUTPUT_INVALID -> 3;
            case SCRIPT_DEFECT -> 4;
            case BUDGET_EXCEEDED -> 6;
            case INCONCLUSIVE -> 5;
        };
    }

    private static boolean containsAny(String message, String[] markers) {
        for (String marker : markers) {
            if (message.contains(marker)) {
                return true;
            }
        }
        return false;
    }
}
