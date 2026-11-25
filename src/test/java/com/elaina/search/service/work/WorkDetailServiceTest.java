package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;

import com.elaina.search.cache.WorkDetailCache;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.manager.WorkGroupLookup;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkSource;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
import com.elaina.search.model.vo.work.WorkSourceStreamVO;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.health.ScriptHealthMonitor;
import com.elaina.search.script.health.ScriptStage;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WorkDetailServiceTest {

    @Test
    @DisplayName("播放源探测遇到人机验证时标记来源，而不是普通失败")
    void should_mark_source_when_verification_required() {
        ScriptProperties properties = new ScriptProperties();
        ScriptRegistry registry = mock(ScriptRegistry.class);
        WorkGroupLookup lookup = mock(WorkGroupLookup.class);
        WorkDetailCache cache = mock(WorkDetailCache.class);

        ScriptMeta meta = new ScriptMeta();
        meta.setName("age");
        meta.setDisplayName("AGE动漫");
        meta.setSearchType("anime");
        meta.setAllowedHosts(List.of("example.com"));
        ScriptDefinition definition = new ScriptDefinition(meta, null, "memory:age.js",
                "function detail(url) { return {}; }");

        when(registry.getDefinitions()).thenReturn(List.of(definition));
        when(registry.invokeDetail(anyString(), anyString(), any()))
                .thenThrow(new ScriptExecutionException(
                        "目标站点需要人工验证: https://example.com/detail/1"));
        when(lookup.find(anyString(), anyString(), any(), any())).thenReturn(WorkItem.builder()
                .title("示例作品")
                .contentType("anime")
                .sources(List.of(WorkSource.builder()
                        .sourceName("AGE动漫")
                        .scriptName("age")
                        .title("AGE 译名")
                        .detailUrl("https://example.com/detail/1")
                        .build()))
                .build());

        WorkDetailService service = new WorkDetailService(properties, registry, lookup, cache, null);
        List<WorkSourceStreamVO> events = new java.util.ArrayList<>();
        service.streamSources("示例作品", "anime", SearchContext.empty(), events::add);

        WorkSourceStreamVO result = events.stream()
                .filter(event -> !"DISCOVERED".equals(event.getStage()))
                .findFirst()
                .orElseThrow();
        assertEquals("FAILED", result.getStage());
        assertTrue(Boolean.TRUE.equals(result.getRequiresVerification()));
        assertEquals("age", result.getVerificationSource());
        assertEquals("https://example.com/detail/1", result.getVerificationUrl());
        assertEquals("AGE 译名", result.getWorkTitle());
        assertTrue(result.getMessage().contains("需要人机验证"));
    }
    @Test
    @DisplayName("脚本层收集到挑战时，即使异常文案没有“需要人工验证”也能标记")
    void should_mark_source_from_collected_challenge() {
        ScriptProperties properties = new ScriptProperties();
        ScriptRegistry registry = mock(ScriptRegistry.class);
        WorkGroupLookup lookup = mock(WorkGroupLookup.class);
        WorkDetailCache cache = mock(WorkDetailCache.class);

        ScriptMeta meta = new ScriptMeta();
        meta.setName("age");
        meta.setDisplayName("AGE动漫");
        meta.setSearchType("anime");
        meta.setAllowedHosts(List.of("example.com"));
        ScriptDefinition definition = new ScriptDefinition(meta, null, "memory:age.js",
                "function detail(url) { return {}; }");

        when(registry.getDefinitions()).thenReturn(List.of(definition));
        when(registry.invokeDetail(anyString(), anyString(), any())).thenAnswer(invocation -> {
            SearchContext context = invocation.getArgument(2);
            context.challenges().add(new CaptchaChallengeVO("challenge-1", "age",
                    "https://example.com/play/1", null, "PENDING"));
            throw new ScriptExecutionException("脚本 detail 执行失败");
        });
        when(lookup.find(anyString(), anyString(), any(), any())).thenReturn(WorkItem.builder()
                .title("示例作品")
                .contentType("anime")
                .sources(List.of(WorkSource.builder()
                        .sourceName("AGE动漫")
                        .scriptName("age")
                        .title("AGE 译名")
                        .detailUrl("https://example.com/detail/1")
                        .build()))
                .build());

        WorkDetailService service = new WorkDetailService(properties, registry, lookup, cache, null);
        List<WorkSourceStreamVO> events = new java.util.ArrayList<>();
        service.streamSources("示例作品", "anime", SearchContext.empty(), events::add);

        WorkSourceStreamVO result = events.stream()
                .filter(event -> !"DISCOVERED".equals(event.getStage()))
                .findFirst()
                .orElseThrow();
        assertEquals("FAILED", result.getStage());
        assertTrue(Boolean.TRUE.equals(result.getRequiresVerification()));
        assertEquals("age", result.getVerificationSource());
        assertEquals("https://example.com/play/1", result.getVerificationUrl());
        assertTrue(result.getMessage().contains("需要人机验证"));
    }

    @Test
    @DisplayName("播放源探测跟随 302 跳到 CDN，最终 206 视为可用")
    void should_follow_redirect_when_probing_source() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location", "/final");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/final", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "video/mp4");
            exchange.sendResponseHeaders(206, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            WorkSourceStreamVO result = probe(
                    base + "/start", "127.0.0.1", host -> "127.0.0.1".equals(host));
            assertEquals("READY", result.getStage());
            assertTrue(Boolean.TRUE.equals(result.getAvailable()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("探测跳转到脚本白名单外的域名时判失败，不跟随")
    void should_reject_redirect_outside_allowed_hosts() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/start", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://evil.test/final");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            WorkSourceStreamVO result = probe(
                    base + "/start", "127.0.0.1", host -> "127.0.0.1".equals(host));
            assertEquals("FAILED", result.getStage());
            assertTrue(!Boolean.TRUE.equals(result.getAvailable()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("详情成功但没有播放地址时记录播放解析失败")
    void should_record_playback_parse_failure() {
        ScriptProperties properties = new ScriptProperties();
        ScriptRegistry registry = mock(ScriptRegistry.class);
        WorkGroupLookup lookup = mock(WorkGroupLookup.class);
        WorkDetailCache cache = mock(WorkDetailCache.class);
        ScriptHealthMonitor monitor = mock(ScriptHealthMonitor.class);

        ScriptMeta meta = new ScriptMeta();
        meta.setName("camstreams");
        meta.setDisplayName("CamStreams");
        meta.setSearchType("drama");
        meta.setAllowedHosts(List.of("camstreams.tv"));
        ScriptDefinition definition = new ScriptDefinition(meta, null, "memory:camstreams.js",
                "function detail(url) { return {}; }");

        when(registry.getDefinitions()).thenReturn(List.of(definition));
        when(registry.invokeDetail(anyString(), anyString(), any())).thenReturn(Map.of(
                "summary", Map.of("title", "示例作品"),
                "units", List.of(),
                "resources", List.of()));
        when(lookup.find(anyString(), anyString(), any(), any())).thenReturn(WorkItem.builder()
                .title("示例作品")
                .contentType("drama")
                .sources(List.of(WorkSource.builder()
                        .sourceName("CamStreams")
                        .scriptName("camstreams")
                        .title("示例作品")
                        .detailUrl("https://camstreams.tv/videos/1/")
                        .build()))
                .build());

        WorkDetailService service = new WorkDetailService(
                properties, registry, lookup, cache, null, monitor);
        List<WorkSourceStreamVO> events = new java.util.ArrayList<>();
        service.streamSources("示例作品", "drama", SearchContext.empty(), events::add);

        verify(monitor).onPlaybackUnavailable(eq("camstreams"),
                eq(ScriptFailureKind.PARSE), anyString());
        verify(monitor, never()).onSuccess("camstreams", ScriptStage.PLAYBACK);
    }

    /**
     * 用本机 HTTP 服务模拟真实的直链跳转，避免单元测试依赖外网。
     * 校验规则由测试注入，只放行回环地址，验证重定向逐跳校验本身。
     */
    private WorkSourceStreamVO probe(String mediaUrl, String refererHost,
                                     java.util.function.Predicate<String> allowedHost) {
        ScriptProperties properties = new ScriptProperties();
        ScriptRegistry registry = mock(ScriptRegistry.class);
        WorkGroupLookup lookup = mock(WorkGroupLookup.class);
        WorkDetailCache cache = mock(WorkDetailCache.class);

        ScriptMeta meta = new ScriptMeta();
        meta.setName("camstreams");
        meta.setDisplayName("CamStreams");
        meta.setSearchType("drama");
        meta.setAllowedHosts(List.of("camstreams.tv", "*.camstreams.tv"));
        ScriptDefinition definition = new ScriptDefinition(meta, null, "memory:camstreams.js",
                "function detail(url) { return {}; }");

        when(registry.getDefinitions()).thenReturn(List.of(definition));
        when(registry.invokeDetail(anyString(), anyString(), any())).thenReturn(Map.of(
                "summary", Map.of("title", "示例作品"),
                "units", List.of(Map.of("type", "EPISODE", "index", 1,
                        "title", "正片", "url", mediaUrl)),
                "resources", List.of()));
        when(lookup.find(anyString(), anyString(), any(), any())).thenReturn(WorkItem.builder()
                .title("示例作品")
                .contentType("drama")
                .sources(List.of(WorkSource.builder()
                        .sourceName("CamStreams")
                        .scriptName("camstreams")
                        .title("示例作品")
                        .detailUrl("http://" + refererHost + "/videos/1/")
                        .build()))
                .build());

        WorkDetailService service = new WorkDetailService(
                properties, registry, lookup, cache, null) {
            @Override
            HttpClient probeHttpClient() {
                return HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
            }

            @Override
            boolean probeTargetAllowed(URI uri, ScriptDefinition script) {
                return allowedHost.test(uri.getHost());
            }
        };
        List<WorkSourceStreamVO> events = new java.util.ArrayList<>();
        service.streamSources("示例作品", "drama", SearchContext.empty(), events::add);
        return events.stream()
                .filter(event -> !"DISCOVERED".equals(event.getStage()))
                .findFirst()
                .orElseThrow();
    }
}
