package com.elaina.search.quality;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.search.SourceHealthVO;
import com.elaina.search.quality.health.SourceHealthService;
import com.elaina.search.quality.health.SourceHealthSnapshot;
import com.elaina.search.quality.health.SourceHealthTracker;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.health.ScriptStage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 来源健康状态推导：冷却、最近失败和验证状态。
 *
 * @author elaina
 */
class SourceHealthServiceTest {

    @Test
    @DisplayName("连续搜索失败达到阈值且仍在冷却时标记为 UNAVAILABLE")
    void should_mark_status_by_cooldown() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        SourceHealthTracker tracker = mock(SourceHealthTracker.class);
        ScriptDefinition definition = mock(ScriptDefinition.class);
        ScriptMeta meta = mock(ScriptMeta.class);
        when(meta.getName()).thenReturn("src1");
        when(meta.getDisplayName()).thenReturn("源一");
        when(meta.getSearchType()).thenReturn("illustration");
        when(definition.meta()).thenReturn(meta);

        when(registry.getDefinitions()).thenReturn(List.of(definition));
        LocalDateTime lastFailure = LocalDateTime.now().minusMinutes(2);
        when(tracker.snapshot("src1")).thenReturn(Optional.of(new SourceHealthSnapshot(
                "src1", 3, 0, 0, null, lastFailure, lastFailure,
                ScriptStage.SEARCH, ScriptFailureKind.NETWORK, "连接超时", null)));
        when(tracker.isCoolingDown("src1", 3, 10 * 60_000L)).thenReturn(true);

        SourceHealthService service = new SourceHealthService(
                registry, tracker, new SearchProperties());

        List<SourceHealthVO> degraded = service.degradedSources();
        assertEquals(1, degraded.size());
        assertEquals("UNAVAILABLE", degraded.get(0).status());
        assertEquals(25, degraded.get(0).score());
        assertEquals("NETWORK", degraded.get(0).lastFailureKind());
    }

    @Test
    @DisplayName("冷却结束后只标记为 DEGRADED，允许继续重试")
    void should_mark_degraded_after_cooldown() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        SourceHealthTracker tracker = mock(SourceHealthTracker.class);
        ScriptDefinition definition = mock(ScriptDefinition.class);
        ScriptMeta meta = mock(ScriptMeta.class);
        when(meta.getName()).thenReturn("src1");
        when(meta.getSearchType()).thenReturn("illustration");
        when(definition.meta()).thenReturn(meta);
        when(registry.getDefinitions()).thenReturn(List.of(definition));
        LocalDateTime old = LocalDateTime.now().minusMinutes(40);
        when(tracker.snapshot("src1")).thenReturn(Optional.of(new SourceHealthSnapshot(
                "src1", 3, 0, 0, null, old, old,
                ScriptStage.SEARCH, ScriptFailureKind.SITE, "HTTP 500", null)));
        when(tracker.isCoolingDown("src1", 3, 10 * 60_000L)).thenReturn(false);

        SourceHealthService service = new SourceHealthService(
                registry, tracker, new SearchProperties());
        assertEquals("DEGRADED", service.degradedSources().get(0).status());
    }

    @Test
    @DisplayName("人机验证优先展示为 VERIFICATION，并且不计入搜索失败")
    void should_mark_verification_pending() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        SourceHealthTracker tracker = mock(SourceHealthTracker.class);
        ScriptDefinition definition = mock(ScriptDefinition.class);
        ScriptMeta meta = mock(ScriptMeta.class);
        when(meta.getName()).thenReturn("src1");
        when(meta.getSearchType()).thenReturn("anime");
        when(definition.meta()).thenReturn(meta);
        when(registry.getDefinitions()).thenReturn(List.of(definition));
        LocalDateTime verified = LocalDateTime.now().minusMinutes(1);
        when(tracker.snapshot("src1")).thenReturn(Optional.of(new SourceHealthSnapshot(
                "src1", 0, 0, 0, null, null, null, null, null, null, verified)));

        SourceHealthService service = new SourceHealthService(
                registry, tracker, new SearchProperties());
        SourceHealthService.SourceHealthView view = service.healthOf("src1");
        assertEquals("VERIFICATION", view.status());
        assertEquals(0, view.searchFailureCount());
    }

    @Test
    @DisplayName("失败次数未达阈值的脚本不出现在降级列表")
    void should_ignore_healthy_source() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        SourceHealthTracker tracker = mock(SourceHealthTracker.class);
        when(registry.getDefinitions()).thenReturn(List.of());
        SourceHealthService service = new SourceHealthService(
                registry, tracker, new SearchProperties());
        assertEquals(0, service.degradedSources().size());
    }
}
