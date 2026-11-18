package com.elaina.search.quality;
import com.elaina.search.quality.health.SourceHealthService;

import java.util.List;

import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.search.SourceHealthVO;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 源健康分测试：失败阈值、冷却状态与健康分换算
 *
 * @author elaina
 */
class SourceHealthServiceTest {

    @Test
    @DisplayName("冷却中的脚本标记为 UNAVAILABLE，冷却结束后标记为 DEGRADED")
    void should_mark_status_by_cooldown() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        ScriptDefinition definition = mock(ScriptDefinition.class);
        ScriptMeta meta = mock(ScriptMeta.class);
        when(meta.getName()).thenReturn("src1");
        when(meta.getDisplayName()).thenReturn("源一");
        when(meta.getSearchType()).thenReturn("illustration");
        when(definition.meta()).thenReturn(meta);

        when(registry.getAccessibleDefinitions(SearchContext.anonymous())).thenReturn(List.of(definition));
        when(registry.failureCount("src1")).thenReturn(3);
        when(registry.isCoolingDown("src1", 3, 10 * 60_000L)).thenReturn(true, false);

        SearchProperties properties = new SearchProperties();
        SourceHealthService service = new SourceHealthService(registry, properties);

        List<SourceHealthVO> first = service.degradedSources(SearchContext.anonymous());
        assertEquals(1, first.size());
        assertEquals("UNAVAILABLE", first.get(0).status());
        assertEquals(25, first.get(0).score());

        // 第二次调用：冷却已结束，允许重试，只展示为观察状态
        List<SourceHealthVO> second = service.degradedSources(SearchContext.anonymous());
        assertEquals("DEGRADED", second.get(0).status());
    }

    @Test
    @DisplayName("失败次数未达阈值的脚本不出现在降级列表")
    void should_ignore_healthy_source() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        when(registry.getAccessibleDefinitions(SearchContext.anonymous())).thenReturn(List.of());
        SourceHealthService service = new SourceHealthService(registry, new SearchProperties());
        assertEquals(0, service.degradedSources(SearchContext.anonymous()).size());
    }
}
