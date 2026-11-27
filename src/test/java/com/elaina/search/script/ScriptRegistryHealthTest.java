package com.elaina.search.script;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.health.ScriptHealthMonitor;
import com.elaina.search.script.health.ScriptStage;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.store.ClasspathScriptStore;
import com.elaina.search.script.store.FileScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 注册中心把真实搜索/详情结果通知给健康记录器；工坊试跑不走这里，因此不计入。
 *
 * @author elaina
 */
class ScriptRegistryHealthTest {

    @TempDir
    Path tempDir;

    private static final String SCRIPT = """
            /* atsume-script
            {"name":"healthsource","searchType":"picture","displayName":"健康测试源","requiresAuth":false}
            */
            function search(keyword, page, opts) {
              if (keyword === '__fail__') { throw new Error('boom'); }
              return { items: [{ title: keyword, url: 'https://example.com/x' }] };
            }
            """;

    private static final String DETAIL_SCRIPT = """
            /* atsume-script
            {"name":"healthdetail","searchType":"picture","displayName":"详情验证源","requiresAuth":false}
            */
            function search(keyword, page, opts) { return { items: [] }; }
            function detail(url) { throw new Error('blocked by challenge'); }
            """;

    @Test
    @DisplayName("搜索成功通知成功，搜索失败通知失败")
    void should_notify_search_result() throws Exception {
        ScriptHealthMonitor monitor = mock(ScriptHealthMonitor.class);
        ScriptRegistry registry = registry(monitor);

        registry.invokeSearch("healthsource", "ok", 1, null,
                com.elaina.search.model.context.SearchContext.empty());
        verify(monitor).onSuccess("healthsource",
                ScriptStage.SEARCH);

        try {
            registry.invokeSearch("healthsource", "__fail__", 1, null,
                    com.elaina.search.model.context.SearchContext.empty());
        } catch (RuntimeException ignored) {
            // 预期失败
        }
        verify(monitor).onFailure(eq("healthsource"),
                eq(ScriptStage.SEARCH), any());
    }

    @Test
    @DisplayName("脚本未实现 detail 不计入失败")
    void should_not_count_missing_detail() throws Exception {
        ScriptHealthMonitor monitor = mock(ScriptHealthMonitor.class);
        ScriptRegistry registry = registry(monitor);

        try {
            registry.invokeDetail("healthsource", "https://example.com/1",
                    com.elaina.search.model.context.SearchContext.empty());
        } catch (RuntimeException ignored) {
            // 预期抛出未实现 detail
        }
        verify(monitor, never()).onFailure(eq("healthsource"),
                eq(ScriptStage.DETAIL), any());
    }

    @Test
    @DisplayName("脚本层收集到验证挑战时按验证处理，不计入详情失败")
    void should_treat_collected_challenge_as_verification() throws Exception {
        ScriptHealthMonitor monitor = mock(ScriptHealthMonitor.class);
        ScriptRegistry registry = registry(monitor);
        com.elaina.search.model.captcha.CaptchaChallengeCollector challenges =
                new com.elaina.search.model.captcha.CaptchaChallengeCollector();
        challenges.add(new com.elaina.search.model.vo.captcha.CaptchaChallengeVO(
                "challenge-1", "healthdetail", "https://example.com/play/1", null, "PENDING"));
        com.elaina.search.model.context.SearchContext context =
                com.elaina.search.model.context.SearchContext.withChallenges(challenges);

        try {
            registry.invokeDetail("healthdetail", "https://example.com/1", context);
        } catch (RuntimeException ignored) {
            // 预期抛出脚本异常
        }
        verify(monitor).onVerification("healthdetail");
        verify(monitor, never()).onFailure(eq("healthdetail"), eq(ScriptStage.DETAIL), any());
    }

    private ScriptRegistry registry(ScriptHealthMonitor monitor) throws Exception {
        Files.writeString(tempDir.resolve("healthsource.js"), SCRIPT, StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("healthdetail.js"), DETAIL_SCRIPT, StandardCharsets.UTF_8);
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        ScriptRegistry registry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new ClasspathScriptStore(), new FileScriptStore(properties)), monitor);
        registry.load();
        return registry;
    }
}
