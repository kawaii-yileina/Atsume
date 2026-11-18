package com.elaina.search.utils.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PostContentSanitizerTest {

    @Test
    void keeps_safe_rich_text_and_media() {
        String html = """
                <h2>标题</h2>
                <p><strong>正文</strong> <a href="https://example.com">链接</a></p>
                <img src="https://example.com/a.png" alt="图">
                <video src="https://example.com/a.mp4" controls></video>
                <audio src="https://example.com/a.mp3" controls></audio>
                <table><tbody><tr><th>列</th><td>值</td></tr></tbody></table>
                """;

        String cleaned = PostContentSanitizer.sanitize(html);

        assertTrue(cleaned.contains("<h2>标题</h2>"));
        assertTrue(cleaned.contains("<strong>正文</strong>"));
        assertTrue(cleaned.contains("<img"));
        assertTrue(cleaned.contains("<video"));
        assertTrue(cleaned.contains("<audio"));
        assertTrue(cleaned.contains("<table>"));
    }

    @Test
    void recognises_media_only_content() {
        String cleaned = PostContentSanitizer.sanitize(
                "<p><img src=\"https://example.com/a.png\" alt=\"图\"></p>");

        assertTrue(PostContentSanitizer.plainText(cleaned).isBlank());
        assertTrue(PostContentSanitizer.hasMedia(cleaned));
    }

    @Test
    void removes_scripts_events_and_unsafe_links() {
        String html = """
                <p onclick="alert(1)">正文</p>
                <script>alert(1)</script>
                <a href="javascript:alert(1)">bad</a>
                <img src="javascript:alert(1)" onerror="alert(1)">
                """;

        String cleaned = PostContentSanitizer.sanitize(html);

        assertFalse(cleaned.contains("<script"));
        assertFalse(cleaned.contains("onclick"));
        assertFalse(cleaned.contains("onerror"));
        assertFalse(cleaned.contains("javascript:"));
        assertEquals("正文 bad", PostContentSanitizer.plainText(cleaned));
    }
}
