package com.elaina.search.quality.health;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.search.limits.SearchLimits;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.search.SourceHealthVO;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 来源健康服务：把持久化的运行状态换算成界面能直接展示的结论。
 *
 * 健康分只作兼容字段保留，不作为主要信息；用户更需要看到“哪一步坏了、上次什么时候正常”。
 *
 * @author elaina
 */
@Component
public class SourceHealthService {

    /**
     * 每次连续搜索失败扣减的健康分（兼容旧接口）
     */
    private static final int SCORE_STEP = 25;

    private static final int SCORE_MAX = 100;

    public static final String STATUS_HEALTHY = "HEALTHY";

    public static final String STATUS_WATCH = "WATCH";

    public static final String STATUS_DEGRADED = "DEGRADED";

    public static final String STATUS_UNAVAILABLE = "UNAVAILABLE";

    public static final String STATUS_VERIFICATION = "VERIFICATION";

    private final ScriptRegistry scriptRegistry;

    private final SourceHealthTracker healthTracker;

    private final int failureSkipThreshold;

    private final long failureSkipCooldownMillis;

    @Autowired
    public SourceHealthService(ScriptRegistry scriptRegistry, SourceHealthTracker healthTracker) {
        this(scriptRegistry, healthTracker,
                SearchLimits.FAILURE_SKIP_THRESHOLD,
                SearchLimits.FAILURE_SKIP_COOLDOWN_MINUTES * 60_000L);
    }

    public SourceHealthService(ScriptRegistry scriptRegistry, SourceHealthTracker healthTracker,
                               int failureSkipThreshold, long failureSkipCooldownMillis) {
        this.scriptRegistry = scriptRegistry;
        this.healthTracker = healthTracker;
        this.failureSkipThreshold = Math.max(1, failureSkipThreshold);
        this.failureSkipCooldownMillis = Math.max(0, failureSkipCooldownMillis);
    }

    /**
     * 当前上下文中出现失败或验证的来源；健康源不返回，避免搜索结果被正常状态刷屏。
     */
    public List<SourceHealthVO> degradedSources() {
        List<SourceHealthVO> result = new ArrayList<>();
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            String name = definition.meta().getName();
            SourceHealthSnapshot snapshot = snapshotOf(name);
            if (snapshot == null || !hasSignal(snapshot)) {
                continue;
            }
            String displayName = definition.meta().getDisplayName();
            if (displayName == null || displayName.isBlank()) {
                displayName = name;
            }
            result.add(new SourceHealthVO(
                    definition.meta().getSearchType(), name, displayName,
                    score(snapshot), status(snapshot), snapshot.searchFailureCount(),
                    snapshot.lastSuccessTime(), snapshot.lastFailureTime(),
                    snapshot.lastFailureStage() == null ? null : snapshot.lastFailureStage().name(),
                    snapshot.lastFailureKind() == null ? null : snapshot.lastFailureKind().name(),
                    snapshot.lastFailureReason(), snapshot.verificationPending()));
        }
        return List.copyOf(result);
    }

    /**
     * 指定类型下出现失败的来源
     */
    public List<SourceHealthVO> degradedSources(String type) {
        if (type == null) {
            return List.of();
        }
        return degradedSources().stream()
                .filter(item -> type.equals(item.type()))
                .toList();
    }

    /**
     * 工坊脚本源行/详情浮层用的健康视图；无记录时返回健康空状态。
     */
    public SourceHealthView healthOf(String scriptName) {
        SourceHealthSnapshot snapshot = snapshotOf(scriptName);
        if (snapshot == null) {
            return SourceHealthView.empty(scriptName);
        }
        return new SourceHealthView(
                scriptName, status(snapshot),
                snapshot.searchFailureCount(), snapshot.detailFailureCount(),
                snapshot.playbackFailureCount(),
                snapshot.lastSuccessTime(), snapshot.lastFailureTime(),
                snapshot.lastFailureStage() == null ? null : snapshot.lastFailureStage().name(),
                snapshot.lastFailureKind() == null ? null : snapshot.lastFailureKind().name(),
                snapshot.lastFailureReason(), snapshot.lastVerificationTime(),
                snapshot.verificationPending());
    }

    /**
     * 重新加载、编辑或回滚脚本后，旧健康记录不再代表新内容。
     */
    public void reset(String scriptName) {
        healthTracker.reset(scriptName);
    }

    private SourceHealthSnapshot snapshotOf(String scriptName) {
        return healthTracker.snapshot(scriptName).orElse(null);
    }

    private boolean hasSignal(SourceHealthSnapshot snapshot) {
        return snapshot.searchFailureCount() > 0
                || snapshot.detailFailureCount() > 0
                || snapshot.playbackFailureCount() > 0
                || snapshot.verificationPending();
    }

    private String status(SourceHealthSnapshot snapshot) {
        int threshold = failureSkipThreshold;
        long cooldownMillis = failureSkipCooldownMillis;
        if (snapshot.searchFailureCount() >= threshold) {
            boolean cooling = healthTracker.isCoolingDown(
                    snapshot.scriptName(), threshold, cooldownMillis);
            return cooling ? STATUS_UNAVAILABLE : STATUS_DEGRADED;
        }
        if (snapshot.verificationPending()) {
            return STATUS_VERIFICATION;
        }
        if (snapshot.searchFailureCount() > 0 || snapshot.detailFailureCount() > 0
                || snapshot.playbackFailureCount() > 0) {
            return STATUS_WATCH;
        }
        return STATUS_HEALTHY;
    }

    private int score(SourceHealthSnapshot snapshot) {
        return Math.max(0, SCORE_MAX - snapshot.searchFailureCount() * SCORE_STEP);
    }

    /**
     * 健康视图：字段直接对应接口和客户端模型。
     */
    public record SourceHealthView(
            String scriptName,
            String status,
            int searchFailureCount,
            int detailFailureCount,
            int playbackFailureCount,
            LocalDateTime lastSuccessTime,
            LocalDateTime lastFailureTime,
            String lastFailureStage,
            String lastFailureKind,
            String lastFailureReason,
            LocalDateTime lastVerificationTime,
            boolean verificationPending) {

        public static SourceHealthView empty(String scriptName) {
            return new SourceHealthView(scriptName, STATUS_HEALTHY, 0, 0, 0,
                    null, null, null, null, null, null, false);
        }
    }
}
