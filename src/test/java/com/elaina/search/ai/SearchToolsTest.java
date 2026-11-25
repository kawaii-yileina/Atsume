package com.elaina.search.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.ai.agent.AgentResultCache;
import com.elaina.search.ai.tools.SearchTools;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.personal.TasteProfileService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Agent 搜索工具单元测试：类型校验、结果缓存和失败降级。
 *
 * @author elaina
 */
class SearchToolsTest {

    private DataSourceRegistry dataSourceRegistry;

    private TypedDataSource dataSource;

    private SearchTools searchTools;

    private AgentResultCache agentResultCache;

    @BeforeEach
    void setUp() {
        dataSourceRegistry = mock(DataSourceRegistry.class);
        dataSource = mock(TypedDataSource.class);
        ScriptRegistry scriptRegistry = mock(ScriptRegistry.class);
        TasteProfileService tasteProfileService = mock(TasteProfileService.class);
        agentResultCache = new AgentResultCache();
        searchTools = new SearchTools(dataSourceRegistry, new SensitiveWordManager(),
                agentResultCache, scriptRegistry, tasteProfileService);
    }

    @Test
    @DisplayName("能力列表只展示已注册的数据源")
    void should_list_only_registered_capabilities() {
        when(dataSourceRegistry.getRegisteredTypes()).thenReturn(List.of("picture"));
        String capabilities = searchTools.listCapabilities("test-session");
        assertTrue(capabilities.contains("picture"));
        assertFalse(capabilities.contains("post"));
    }

    @Test
    @DisplayName("未注册类型拒绝执行")
    void should_reject_unregistered_type() {
        when(dataSourceRegistry.isRegistered("hack")).thenReturn(false);
        String result = searchTools.executeSearchPlan("test-session", "hack", "java", 1);
        assertTrue(result.contains("hack"));
    }

    @Test
    @DisplayName("搜索结果写入会话缓存")
    void should_cache_result_and_return_summary() {
        when(dataSourceRegistry.isRegistered("picture")).thenReturn(true);
        when(dataSourceRegistry.getDataSourceByType("picture")).thenReturn(dataSource);
        when(dataSource.doSearch(anyString(), anyLong(), anyLong(), any()))
                .thenReturn(new Page<>(1, 10, 0));

        String result = searchTools.executeSearchPlan("test-session", "picture", "java", 1);

        assertTrue(result.contains("0"));
        assertFalse(agentResultCache.drain("test-session").isEmpty());
    }

    @Test
    @DisplayName("数据源异常时返回可读的降级提示")
    void should_degrade_when_source_fails() {
        when(dataSourceRegistry.isRegistered("picture")).thenReturn(true);
        when(dataSourceRegistry.getDataSourceByType("picture")).thenReturn(dataSource);
        when(dataSource.doSearch(anyString(), anyLong(), anyLong(), any()))
                .thenThrow(new RuntimeException("source down"));

        String result = searchTools.executeSearchPlan("test-session", "picture", "java", 1);

        assertTrue(result.contains("降级"));
    }
}
