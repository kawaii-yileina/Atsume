package com.elaina.search.utils;
import com.elaina.search.utils.text.HtmlTextExtractor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HTML 正文提取工具测试
 *
 * @author elaina
 */
class HtmlTextExtractorTest {

    @Test
    @DisplayName("去除脚本/样式，仅保留正文文本")
    void should_extract_plain_text() {
        String html = "<html><head><style>.a{color:red}</style><script>bad()</script></head>"
                + "<body><h1>Hello</h1><p>World</p></body></html>";
        String text = HtmlTextExtractor.toPlainText(html, 100);
        assertTrue(text.contains("Hello"));
        assertTrue(text.contains("World"));
        assertFalse(text.contains("bad"));
        assertFalse(text.contains("color:red"));
    }

    @Test
    @DisplayName("按上限截断")
    void should_truncate() {
        String html = "<body>" + "x".repeat(100) + "</body>";
        assertTrue(HtmlTextExtractor.toPlainText(html, 10).length() <= 10);
    }
}
