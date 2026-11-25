package com.elaina.search.quality;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import com.elaina.search.mapper.script.ScriptSourceHealthMapper;
import com.elaina.search.model.entity.script.ScriptSourceHealth;
import com.elaina.search.quality.health.ScriptFailureClassifier;
import com.elaina.search.quality.health.SourceHealthSnapshot;
import com.elaina.search.quality.health.SourceHealthTracker;
import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.health.ScriptStage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 来源健康记录：计数、冷却、恢复、验证和落库失败容错。
 *
 * @author elaina
 */
class SourceHealthTrackerTest {

    private ScriptSourceHealthMapper mapper;

    private MutableClock clock;

    private SourceHealthTracker tracker;

    @BeforeEach
    void setUp() {
        mapper = mock(ScriptSourceHealthMapper.class);
        clock = new MutableClock(Instant.parse("2026-11-24T10:00:00Z"));
        tracker = new SourceHealthTracker(mapper, new ScriptFailureClassifier(), clock);
    }

    @Test
    @DisplayName("搜索失败累计，达到阈值后进入冷却，冷却到期自动允许重试")
    void should_count_failures_and_cool_down() {
        for (int i = 0; i < 3; i++) {
            tracker.onFailure("age", ScriptStage.SEARCH, new RuntimeException("连接超时"));
        }
        SourceHealthSnapshot snapshot = tracker.snapshot("age").orElseThrow();
        assertEquals(3, snapshot.searchFailureCount());
        assertEquals(ScriptStage.SEARCH, snapshot.lastFailureStage());
        assertTrue(tracker.isCoolingDown("age", 3, Duration.ofMinutes(10).toMillis()));

        clock.advance(Duration.ofMinutes(11));
        assertFalse(tracker.isCoolingDown("age", 3, Duration.ofMinutes(10).toMillis()));
    }

    @Test
    @DisplayName("详情失败不影响搜索冷却，避免详情坏掉时整源被跳过")
    void detail_failure_should_not_cool_down_search() {
        for (int i = 0; i < 5; i++) {
            tracker.onFailure("age", ScriptStage.DETAIL, new RuntimeException("页面结构解析失败"));
        }
        assertEquals(0, tracker.consecutiveSearchFailures("age"));
        assertEquals(5, tracker.snapshot("age").orElseThrow().detailFailureCount());
        assertFalse(tracker.isCoolingDown("age", 3, Duration.ofMinutes(10).toMillis()));
    }

    @Test
    @DisplayName("任意阶段成功清零该阶段失败并更新最近成功时间")
    void success_should_reset_stage_failures() {
        tracker.onFailure("age", ScriptStage.SEARCH, new RuntimeException("HTTP 500"));
        tracker.onPlaybackUnavailable("age", ScriptFailureKind.PARSE, "没有播放地址");

        tracker.onSuccess("age", ScriptStage.SEARCH);

        SourceHealthSnapshot snapshot = tracker.snapshot("age").orElseThrow();
        assertEquals(0, snapshot.searchFailureCount());
        assertEquals(1, snapshot.playbackFailureCount());
        assertEquals(LocalDateTime.now(clock), snapshot.lastSuccessTime());
    }

    @Test
    @DisplayName("人机验证只记录验证时间，不增加失败次数")
    void verification_should_not_count_as_failure() {
        tracker.onFailure("age", ScriptStage.DETAIL,
                new RuntimeException("目标站点需要人工验证: https://example.com/x"));

        SourceHealthSnapshot snapshot = tracker.snapshot("age").orElseThrow();
        assertEquals(0, snapshot.searchFailureCount());
        assertEquals(0, snapshot.detailFailureCount());
        assertEquals(LocalDateTime.now(clock), snapshot.lastVerificationTime());
        assertTrue(snapshot.verificationPending());
    }

    @Test
    @DisplayName("落库失败只告警，不影响内存计数和调用方")
    void persistence_failure_should_not_break_search() {
        when(mapper.selectById("age")).thenReturn(null);
        doThrow(new RuntimeException("database is locked")).when(mapper)
                .insert(any(ScriptSourceHealth.class));

        assertDoesNotThrow(() -> tracker.onFailure(
                "age", ScriptStage.SEARCH, new RuntimeException("连接超时")));
        assertEquals(1, tracker.consecutiveSearchFailures("age"));
    }

    @Test
    @DisplayName("启动时加载已有记录，重启后状态不归零")
    void should_load_existing_rows() {
        ScriptSourceHealth row = new ScriptSourceHealth();
        row.setScriptName("age");
        row.setSearchFailureCount(2);
        row.setDetailFailureCount(1);
        row.setPlaybackFailureCount(0);
        row.setLastFailureStage("SEARCH");
        row.setLastFailureKind("NETWORK");
        row.setLastFailureReason("连接超时");
        when(mapper.selectList(null)).thenReturn(List.of(row));

        tracker.load();

        SourceHealthSnapshot snapshot = tracker.snapshot("age").orElseThrow();
        assertEquals(2, snapshot.searchFailureCount());
        assertEquals(1, snapshot.detailFailureCount());
    }

    @Test
    @DisplayName("重置会同时清理内存和数据库")
    void reset_should_clear_memory_and_database() {
        tracker.onFailure("age", ScriptStage.SEARCH, new RuntimeException("连接超时"));
        tracker.reset("age");

        assertEquals(Optional.empty(), tracker.snapshot("age"));
        verify(mapper).deleteById("age");
    }

    /**
     * 可推进的测试时钟，用于验证冷却到期。
     */
    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
