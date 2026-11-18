package com.elaina.search.ai;
import com.elaina.search.ai.agent.AgentResultCache;
import com.elaina.search.ai.tools.SearchTools;

import java.util.List;
import java.util.concurrent.Executors;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.entity.content.Post;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.service.user.UserService;


import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 智能体工具集单元测试：类型白名单 / 关键词清洗 / 结果缓存与降级
 *
 * @author elaina
 */
class SearchToolsTest {

    private DataSourceRegistry dataSourceRegistry;

    private PostService postService;

    private SearchTools searchTools;

    private AgentResultCache agentResultCache;

    @BeforeEach
    void setUp() {
        dataSourceRegistry = mock(DataSourceRegistry.class);
        postService = mock(PostService.class);
        UserService userService = mock(UserService.class);
        ScriptRegistry scriptRegistry = mock(ScriptRegistry.class);
        TasteProfileService tasteProfileService = mock(TasteProfileService.class);
        agentResultCache = new AgentResultCache();
        searchTools = new SearchTools(dataSourceRegistry, new SensitiveWordManager(),
                agentResultCache, postService, userService, scriptRegistry, tasteProfileService);
    }

    @Test
    @DisplayName("能力清单：仅列出注册表中真实存在的类型")
    void should_list_only_registered_capabilities() {
        when(dataSourceRegistry.getRegisteredTypes()).thenReturn(List.of("post", "user"));
        String capabilities = searchTools.listCapabilities("test-session");
        assertTrue(capabilities.contains("post"));
        assertTrue(capabilities.contains("user"));
        assertFalse(capabilities.contains("picture"));
    }

    @Test
    @DisplayName("类型白名单：未注册类型拒绝执行")
    void should_reject_unregistered_type() {
        when(dataSourceRegistry.isRegistered("hack")).thenReturn(false);
        String result = searchTools.executeSearchPlan("test-session", "hack", "java", 1);
        assertTrue(result.contains("不可用"));
    }

    @Test
    @DisplayName("正常搜索：结果写入会话缓存，返回摘要给 LLM")
    void should_cache_result_and_return_summary() {
        when(dataSourceRegistry.isRegistered("post")).thenReturn(true);
        when(postService.searchFromEs(any(PostQueryRequest.class))).thenReturn(new Page<>(1, 10, 0));
        when(postService.getPostVOPage(any())).thenReturn(new Page<>(1, 10, 0));

        String result = searchTools.executeSearchPlan("test-session", "post", "java", 1);

        assertTrue(result.contains("0 条结果"));
        // 结果块已入缓存（空结果也应有块记录，drain 验证）
        assertFalse(agentResultCache.drain("test-session").isEmpty());
    }

    @Test
    @DisplayName("数据源异常降级：不抛异常，返回降级文案")
    void should_degrade_when_source_fails() {
        when(dataSourceRegistry.isRegistered("post")).thenReturn(true);
        when(postService.searchFromEs(any())).thenThrow(new RuntimeException("es down"));
        String result = searchTools.executeSearchPlan("test-session", "post", "java", 1);
        assertTrue(result.contains("暂时不可用"));
    }
}
