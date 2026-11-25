package com.elaina.search.script.media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * m3u8 改写测试：分片、子列表、密钥和初始化段都要经过本地代理。
 *
 * @author elaina
 */
class HlsPlaylistRewriterTest {

    private static final URI BASE = URI.create("https://cdn.example.com/hls/show/index.m3u8?token=abc");

    private static String proxy(URI target) {
        return "/api/media/proxy?src=" + target;
    }

    @Test
    @DisplayName("相对分片按播放列表地址解析")
    void should_resolve_relative_segments() {
        String playlist = """
                #EXTM3U
                #EXTINF:6.0,
                seg-1.ts
                #EXTINF:6.0,
                seg-2.ts
                """;
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, BASE, HlsPlaylistRewriterTest::proxy);
        assertTrue(rewritten.contains("/api/media/proxy?src=https://cdn.example.com/hls/show/seg-1.ts"));
        assertTrue(rewritten.contains("/api/media/proxy?src=https://cdn.example.com/hls/show/seg-2.ts"));
        assertTrue(rewritten.startsWith("#EXTM3U\n"));
    }

    @Test
    @DisplayName("绝对地址和查询参数保持不变")
    void should_keep_absolute_urls_and_query() {
        String playlist = "#EXTM3U\nhttps://other.example.com/a/seg.ts?sig=1&x=2\n";
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, BASE, HlsPlaylistRewriterTest::proxy);
        assertTrue(rewritten.contains("/api/media/proxy?src=https://other.example.com/a/seg.ts?sig=1&x=2"));
    }

    @Test
    @DisplayName("密钥、初始化和子列表的 URI 属性也要改写")
    void should_rewrite_uri_attributes() {
        String playlist = """
                #EXTM3U
                #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x1
                #EXT-X-MAP:URI="init.mp4"
                #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",URI="audio/index.m3u8"
                #EXT-X-STREAM-INF:BANDWIDTH=800000
                high/index.m3u8
                """;
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, BASE, HlsPlaylistRewriterTest::proxy);
        assertTrue(rewritten.contains("URI=\"/api/media/proxy?src=https://cdn.example.com/hls/show/key.bin\""));
        assertTrue(rewritten.contains("URI=\"/api/media/proxy?src=https://cdn.example.com/hls/show/init.mp4\""));
        assertTrue(rewritten.contains(
                "URI=\"/api/media/proxy?src=https://cdn.example.com/hls/show/audio/index.m3u8\""));
        assertTrue(rewritten.contains(
                "/api/media/proxy?src=https://cdn.example.com/hls/show/high/index.m3u8"));
        assertTrue(rewritten.contains("#EXT-X-STREAM-INF:BANDWIDTH=800000"));
    }

    @Test
    @DisplayName("注释和空行原样保留")
    void should_keep_comments_and_blank_lines() {
        String playlist = "#EXTM3U\n\n#EXT-X-VERSION:3\n\n#EXTINF:4,\nseg.ts\n";
        String rewritten = HlsPlaylistRewriter.rewrite(playlist, BASE, HlsPlaylistRewriterTest::proxy);
        assertEquals("#EXTM3U\n\n#EXT-X-VERSION:3\n\n#EXTINF:4,\n"
                + "/api/media/proxy?src=https://cdn.example.com/hls/show/seg.ts\n", rewritten);
    }

    @Test
    @DisplayName("空内容和空地址不会抛异常")
    void should_tolerate_empty_input() {
        assertEquals("", HlsPlaylistRewriter.rewrite("", BASE, HlsPlaylistRewriterTest::proxy));
        assertEquals(null, HlsPlaylistRewriter.rewrite(null, BASE, HlsPlaylistRewriterTest::proxy));
    }
}
