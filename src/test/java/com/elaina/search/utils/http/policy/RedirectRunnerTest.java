package com.elaina.search.utils.http.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 重定向执行器测试：跳转跟随、跳数上限、每跳重校验和 307/308 方法保留规则。
 *
 * @author elaina
 */
class RedirectRunnerTest {

    private static final URI START = URI.create("https://example.com/start");

    @Test
    @DisplayName("跟随 302 到最终地址，并记录每一跳的上一状态")
    void should_follow_redirect_chain() throws Exception {
        List<URI> requested = new ArrayList<>();
        List<Integer> previousStatuses = new ArrayList<>();

        RedirectRunner.Outcome<String> outcome = RedirectRunner.follow(
                START, RedirectPolicy.of(3), uri -> uri,
                (uri, hop, previousStatus) -> {
                    requested.add(uri);
                    previousStatuses.add(previousStatus);
                    return hop == 0
                            ? new RedirectRunner.Response<>(302, "/next", null)
                            : new RedirectRunner.Response<>(200, null, "ok");
                });

        assertEquals(2, requested.size());
        assertEquals(URI.create("https://example.com/next"), requested.get(1));
        assertEquals(null, previousStatuses.get(0));
        assertEquals(302, previousStatuses.get(1));
        assertEquals(URI.create("https://example.com/next"), outcome.uri());
        assertEquals("ok", outcome.response().body());
    }

    @Test
    @DisplayName("每一跳都重新校验地址，校验失败中止")
    void should_revalidate_every_hop() {
        assertThrows(IllegalStateException.class, () -> RedirectRunner.follow(
                START, RedirectPolicy.of(3),
                uri -> {
                    throw new IllegalStateException("目标不在白名单");
                },
                (uri, hop, previousStatus) ->
                        new RedirectRunner.Response<>(302, "/private", null)));
    }

    @Test
    @DisplayName("达到跳数上限时原样返回最后一次 3xx，由调用方决定怎么报错")
    void should_return_last_redirect_when_hops_exhausted() throws Exception {
        RedirectRunner.Outcome<String> outcome = RedirectRunner.follow(
                START, RedirectPolicy.of(1), uri -> uri,
                (uri, hop, previousStatus) ->
                        new RedirectRunner.Response<>(302, "/loop", null));

        assertTrue(RedirectPolicy.isRedirect(outcome.response().status()));
        assertEquals(URI.create("https://example.com/loop"), outcome.uri());
    }

    @Test
    @DisplayName("3xx 缺少 Location 时按最后一跳返回")
    void should_stop_when_location_missing() throws Exception {
        RedirectRunner.Outcome<String> outcome = RedirectRunner.follow(
                START, RedirectPolicy.of(3), uri -> uri,
                (uri, hop, previousStatus) ->
                        new RedirectRunner.Response<>(302, "  ", null));

        assertEquals(URI.create("https://example.com/start"), outcome.uri());
        assertEquals(302, outcome.response().status());
    }

    @Test
    @DisplayName("只有 307/308 保留原方法，其余跳转按浏览器语义改 GET")
    void should_only_keep_method_for_307_and_308() {
        assertTrue(RedirectPolicy.keepsMethod(307));
        assertTrue(RedirectPolicy.keepsMethod(308));
        assertTrue(!RedirectPolicy.keepsMethod(301));
        assertTrue(!RedirectPolicy.keepsMethod(302));
        assertTrue(!RedirectPolicy.keepsMethod(303));
        assertTrue(!RedirectPolicy.isRedirect(200));
    }
}
