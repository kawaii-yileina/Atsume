package com.elaina.search.script.doctor.probe;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 单次探查的抓取结果统计。
 *
 * 用来判断问题出在源站还是脚本：整场探查一次都没成功、失败又全是 401/403/429/5xx
 * 或网络异常时，说明目标站点整体不可用，继续生成脚本只会白耗模型调用。
 *
 * 只在 2xx 或明确的源站级失败时计数；404 之类"地址写错了"的结果不计入，
 * 否则模型猜错路径也会被误判成站点故障。
 *
 * @author elaina
 */
public final class ProbeObservation {

    private int successCount;

    private int failureCount;

    private int networkFailureCount;

    private final Set<Integer> failureStatuses = new LinkedHashSet<>();

    /**
     * 记录一次成功抓取。
     */
    public synchronized void recordSuccess() {
        successCount++;
    }

    /**
     * 记录一次源站级 HTTP 失败（401/403/429/5xx）。
     */
    public synchronized void recordFailureStatus(int status) {
        failureCount++;
        failureStatuses.add(status);
    }

    /**
     * 记录一次网络层失败（超时、连接重置、DNS 失败）。
     */
    public synchronized void recordNetworkFailure() {
        failureCount++;
        networkFailureCount++;
    }

    public synchronized int successCount() {
        return successCount;
    }

    public synchronized int failureCount() {
        return failureCount;
    }

    /**
     * 整场探查没有任何成功抓取，且至少出现过一次源站级失败。
     */
    public synchronized boolean sourceBlocked() {
        return successCount == 0 && failureCount > 0;
    }

    /**
     * 失败原因摘要，用于用户可见的错误信息。
     */
    public synchronized String failureSummary() {
        List<String> parts = new ArrayList<>();
        if (!failureStatuses.isEmpty()) {
            parts.add("HTTP " + failureStatuses.stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining("/")));
        }
        if (networkFailureCount > 0) {
            parts.add("网络异常 " + networkFailureCount + " 次");
        }
        return String.join("，", parts);
    }
}
