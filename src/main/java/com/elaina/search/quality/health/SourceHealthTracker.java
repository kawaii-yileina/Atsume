package com.elaina.search.quality.health;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.elaina.search.model.entity.script.ScriptSourceHealth;
import com.elaina.search.mapper.script.ScriptSourceHealthMapper;
import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.health.ScriptHealthMonitor;
import com.elaina.search.script.health.ScriptStage;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 来源健康的内存状态与持久化。
 *
 * 设计取舍：
 * 1. 内存是运行期事实来源，SQLite 只做持久化；搜索路径不会因为写库失败而中断。
 * 2. 失败立即落库，成功做 10 分钟防抖，避免每次搜索都写一行。
 * 3. 每个脚本一把对象锁，保证并发搜索下计数和落库顺序一致；不同脚本互不阻塞。
 *
 * @author elaina
 */
@Component
@Slf4j
public class SourceHealthTracker implements ScriptHealthMonitor {

    /**
     * 成功状态写入间隔：同一脚本 10 分钟内重复成功只更新内存，不反复写库
     */
    private static final Duration SUCCESS_PERSIST_INTERVAL = Duration.ofMinutes(10);

    private final ScriptSourceHealthMapper mapper;

    private final ScriptFailureClassifier classifier;

    private final Clock clock;

    private final Map<String, Entry> entries = new java.util.concurrent.ConcurrentHashMap<>();

    private volatile boolean loaded = false;

    private final Object loadLock = new Object();

@Autowired
    public SourceHealthTracker(ScriptSourceHealthMapper mapper, ScriptFailureClassifier classifier) {
        this(mapper, classifier, Clock.systemDefaultZone());
    }

    public SourceHealthTracker(ScriptSourceHealthMapper mapper, ScriptFailureClassifier classifier, Clock clock) {
        this.mapper = mapper;
        this.classifier = classifier;
        this.clock = clock;
    }

    /**
     * 从数据库加载已有健康记录；第一次读取或写入前执行一次。
     *
     * 启动时不再自动加载：这一步会查一次数据库，只有搜索/工坊才用得到。
     * 正常启动由后台预热完成，异常情况下第一次使用时兜底加载。
     */
    public void load() {
        if (loaded) {
            return;
        }
        synchronized (loadLock) {
            if (loaded) {
                return;
            }
            try {
                List<ScriptSourceHealth> rows = mapper.selectList(null);
                for (ScriptSourceHealth row : rows) {
                    if (row == null || row.getScriptName() == null || row.getScriptName().isBlank()) {
                        continue;
                    }
                    entries.put(row.getScriptName(), fromEntity(row));
                }
                log.info("来源健康记录已加载 {} 条", entries.size());
            } catch (RuntimeException e) {
                log.warn("来源健康记录加载失败，本次运行仅保留内存状态: {}", e.getMessage());
            }
            // 失败也标记为已尝试，避免每次请求都重复查库；本次运行按空记录处理。
            loaded = true;
        }
    }

    /**
     * 启动预热：后台把已有记录读进内存，第一次搜索时不必再查。
     */
    public void warmUp() {
        load();
    }

    @Override
    public void onSuccess(String scriptName, ScriptStage stage) {
        if (isBlank(scriptName) || stage == null) {
            return;
        }
        load();
        Entry entry = entryOf(scriptName);
        boolean persist;
        synchronized (entry) {
            LocalDateTime now = LocalDateTime.now(clock);
            boolean recovered = entry.totalFailures() > 0;
            switch (stage) {
                case SEARCH -> entry.searchFailures = 0;
                case DETAIL -> entry.detailFailures = 0;
                case PLAYBACK -> entry.playbackFailures = 0;
            }
            entry.lastSuccessTime = now;
            // 从失败恢复必须立刻落库；持续成功则按 10 分钟防抖
            persist = recovered || entry.lastSuccessPersistTime == null
                    || Duration.between(entry.lastSuccessPersistTime, now).compareTo(
                            SUCCESS_PERSIST_INTERVAL) >= 0;
            if (persist) {
                entry.lastSuccessPersistTime = now;
            }
            if (persist) {
                persistLocked(scriptName, entry, now);
            }
        }
    }

    @Override
    public void onFailure(String scriptName, ScriptStage stage, RuntimeException error) {
        if (isBlank(scriptName) || stage == null) {
            return;
        }
        load();
        ScriptFailureClassifier.Classification classified = classifier.classify(
                error == null ? new IllegalStateException("未知错误") : error);
        if (classified.verification()) {
            // 人机验证不是源故障：只记录时间，不增加失败次数
            onVerification(scriptName);
            return;
        }
        recordFailure(scriptName, stage, classified.kind(), classified.reason());
    }

    @Override
    public void onPlaybackUnavailable(String scriptName, ScriptFailureKind kind, String reason) {
        load();
        recordFailure(scriptName, ScriptStage.PLAYBACK,
                kind == null ? ScriptFailureKind.UNKNOWN : kind, reason);
    }

    @Override
    public void onVerification(String scriptName) {
        if (isBlank(scriptName)) {
            return;
        }
        load();
        Entry entry = entryOf(scriptName);
        synchronized (entry) {
            LocalDateTime now = LocalDateTime.now(clock);
            entry.lastVerificationTime = now;
            persistLocked(scriptName, entry, now);
        }
    }

    @Override
    public int consecutiveSearchFailures(String scriptName) {
        load();
        Entry entry = scriptName == null ? null : entries.get(scriptName);
        if (entry == null) {
            return 0;
        }
        synchronized (entry) {
            return entry.searchFailures;
        }
    }

    @Override
    public boolean isCoolingDown(String scriptName, int threshold, long cooldownMillis) {
        load();
        Entry entry = scriptName == null ? null : entries.get(scriptName);
        if (entry == null) {
            return false;
        }
        synchronized (entry) {
            if (entry.searchFailures < Math.max(1, threshold) || entry.lastSearchFailureTime == null) {
                return false;
            }
            long elapsed = Duration.between(entry.lastSearchFailureTime,
                    LocalDateTime.now(clock)).toMillis();
            return elapsed < Math.max(0, cooldownMillis);
        }
    }

    /**
     * 读取单个脚本的健康快照；没有记录时返回空。
     */
    public Optional<SourceHealthSnapshot> snapshot(String scriptName) {
        load();
        Entry entry = scriptName == null ? null : entries.get(scriptName);
        if (entry == null) {
            return Optional.empty();
        }
        synchronized (entry) {
            return Optional.of(entry.snapshot(scriptName));
        }
    }

    /**
     * 全部健康快照（工坊批量展示用）。
     */
    public List<SourceHealthSnapshot> snapshots() {
        load();
        return entries.entrySet().stream()
                .map(mapEntry -> {
                    Entry entry = mapEntry.getValue();
                    synchronized (entry) {
                        return entry.snapshot(mapEntry.getKey());
                    }
                })
                .toList();
    }

    /**
     * 清除单个脚本的健康记录：脚本内容变更、用户手动重置时调用。
     */
    public void reset(String scriptName) {
        if (isBlank(scriptName)) {
            return;
        }
        entries.remove(scriptName);
        try {
            mapper.deleteById(scriptName);
        } catch (RuntimeException e) {
            log.warn("清除来源健康记录失败, script={}, reason={}", scriptName, e.getMessage());
        }
    }

    private void recordFailure(String scriptName, ScriptStage stage, ScriptFailureKind kind, String reason) {
        String safeReason = classifier.sanitize(reason);
        Entry entry = entryOf(scriptName);
        synchronized (entry) {
            LocalDateTime now = LocalDateTime.now(clock);
            switch (stage) {
                case SEARCH -> {
                    entry.searchFailures++;
                    entry.lastSearchFailureTime = now;
                }
                case DETAIL -> entry.detailFailures++;
                case PLAYBACK -> entry.playbackFailures++;
            }
            entry.lastFailureTime = now;
            entry.lastFailureStage = stage;
            entry.lastFailureKind = kind;
            entry.lastFailureReason = safeReason;
            persistLocked(scriptName, entry, now);
        }
    }

    /**
     * 落库失败只告警：健康统计是诊断能力，不能反向拖垮搜索。
     */
    private void persistLocked(String scriptName, Entry entry, LocalDateTime now) {
        ScriptSourceHealth row = entry.toEntity(scriptName, now);
        try {
            if (mapper.selectById(scriptName) == null) {
                mapper.insert(row);
            } else {
                mapper.updateById(row);
            }
        } catch (RuntimeException e) {
            log.warn("写入来源健康记录失败, script={}, reason={}", scriptName, e.getMessage());
        }
    }

    private Entry entryOf(String scriptName) {
        return entries.computeIfAbsent(scriptName, key -> new Entry());
    }

    private Entry fromEntity(ScriptSourceHealth row) {
        Entry entry = new Entry();
        entry.searchFailures = valueOrZero(row.getSearchFailureCount());
        entry.detailFailures = valueOrZero(row.getDetailFailureCount());
        entry.playbackFailures = valueOrZero(row.getPlaybackFailureCount());
        entry.lastSuccessTime = row.getLastSuccessTime();
        entry.lastSearchFailureTime = row.getLastSearchFailureTime();
        entry.lastFailureTime = row.getLastFailureTime();
        entry.lastFailureStage = parseStage(row.getLastFailureStage());
        entry.lastFailureKind = parseKind(row.getLastFailureKind());
        entry.lastFailureReason = row.getLastFailureReason();
        entry.lastVerificationTime = row.getLastVerificationTime();
        entry.lastSuccessPersistTime = row.getLastSuccessTime();
        return entry;
    }

    private int valueOrZero(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }

    private ScriptStage parseStage(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ScriptStage.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private ScriptFailureKind parseKind(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ScriptFailureKind.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 单脚本可变状态；所有读写都在 tracker 的对象锁内完成。
     */
    private static final class Entry {

        private int searchFailures;

        private int detailFailures;

        private int playbackFailures;

        private LocalDateTime lastSuccessTime;

        private LocalDateTime lastSearchFailureTime;

        private LocalDateTime lastFailureTime;

        private ScriptStage lastFailureStage;

        private ScriptFailureKind lastFailureKind;

        private String lastFailureReason;

        private LocalDateTime lastVerificationTime;

        private LocalDateTime lastSuccessPersistTime;

        private int totalFailures() {
            return searchFailures + detailFailures + playbackFailures;
        }

        private SourceHealthSnapshot snapshot(String scriptName) {
            return new SourceHealthSnapshot(scriptName, searchFailures, detailFailures,
                    playbackFailures, lastSuccessTime, lastSearchFailureTime, lastFailureTime,
                    lastFailureStage, lastFailureKind, lastFailureReason, lastVerificationTime);
        }

        private ScriptSourceHealth toEntity(String scriptName, LocalDateTime now) {
            ScriptSourceHealth row = new ScriptSourceHealth();
            row.setScriptName(scriptName);
            row.setSearchFailureCount(searchFailures);
            row.setDetailFailureCount(detailFailures);
            row.setPlaybackFailureCount(playbackFailures);
            row.setLastSuccessTime(lastSuccessTime);
            row.setLastSearchFailureTime(lastSearchFailureTime);
            row.setLastFailureTime(lastFailureTime);
            row.setLastFailureStage(lastFailureStage == null ? null : lastFailureStage.name());
            row.setLastFailureKind(lastFailureKind == null ? null : lastFailureKind.name());
            row.setLastFailureReason(lastFailureReason);
            row.setLastVerificationTime(lastVerificationTime);
            row.setUpdateTime(now);
            return row;
        }
    }
}
