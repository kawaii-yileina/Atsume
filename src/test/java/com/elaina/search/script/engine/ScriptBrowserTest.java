package com.elaina.search.script.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScriptBrowserTest {

    @Test
    @DisplayName("渲染后的 video/src 会被读出")
    void should_read_video_src_from_rendered_html() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        when(fetcher.fetchHtml(eq("https://93.184.216.34/play"), anyList(), anyList()))
                .thenReturn("<html><body><video src=\"https://93.184.216.34/1.m3u8\"></video></body></html>");
        ScriptBrowser browser = new ScriptBrowser(fetcher,
                List.of("93.184.216.34"), List.of(), List.of());

        assertEquals("https://93.184.216.34/1.m3u8",
                browser.videoSrc("https://93.184.216.34/play"));
    }

    @Test
    @DisplayName("渲染遇到验证页时记录挑战，供播放源探测标记")
    void should_record_challenge_when_browser_hits_verification() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        when(fetcher.fetchHtml(eq("https://93.184.216.34/play"), anyList(), anyList()))
                .thenReturn(null);
        when(fetcher.wasLastChallenge()).thenReturn(true);
        CaptchaChallengeCollector collector = new CaptchaChallengeCollector();
        ScriptBrowser browser = new ScriptBrowser(fetcher,
                List.of("93.184.216.34"), List.of(), List.of(),
                collector, "demo");

        assertEquals("", browser.renderHtml("https://93.184.216.34/play"));
        assertEquals(1, collector.snapshot().size());
        assertEquals("demo", collector.snapshot().get(0).source());
        assertEquals("https://93.184.216.34/play", collector.snapshot().get(0).url());
    }

    @Test
    @DisplayName("video 地址主机不在 allowedHosts 时不返回，避免绕过白名单")
    void should_reject_video_src_outside_allowlist() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        when(fetcher.fetchHtml(eq("https://93.184.216.34/play"), anyList(), anyList()))
                .thenReturn("<html><body><video src=\"https://8.8.8.8/1.m3u8\"></video></body></html>");
        ScriptBrowser browser = new ScriptBrowser(fetcher,
                List.of("93.184.216.34"), List.of(), List.of());

        assertEquals("", browser.videoSrc("https://93.184.216.34/play"));
    }

    @Test
    @DisplayName("不在 allowedHosts 的地址不会启动浏览器")
    void should_reject_host_outside_allowlist() {
        BrowserPageFetcher fetcher = mock(BrowserPageFetcher.class);
        when(fetcher.available()).thenReturn(true);
        ScriptBrowser browser = new ScriptBrowser(fetcher,
                List.of("93.184.216.34"), List.of(), List.of());

        assertEquals("", browser.videoSrc("https://8.8.8.8/play"));
        verify(fetcher, never()).fetchHtml(any(), anyList(), anyList());
    }
}
