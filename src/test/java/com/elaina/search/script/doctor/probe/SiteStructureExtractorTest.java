package com.elaina.search.script.doctor.probe;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 页面结构提取测试：搜索表单 action、参数名和相关链接必须来自真实 HTML。
 *
 * @author elaina
 */
class SiteStructureExtractorTest {

    private static final String HTML = """
            <html>
              <head><title>示例站</title></head>
              <body>
                <form action="/search/" method="get">
                  <input name="q" type="text" placeholder="输入关键词">
                  <input name="cat" type="hidden" value="8933">
                </form>
                <a href="/search/?cat=8933&sort=latest&q=%E4%B8%9D%E8%A2%9C">站内搜索</a>
                <a href="/category/demo/">分类一</a>
                <a href="/about">关于</a>
                <article class="post-card">
                  <a href="https://example.com/post/sample-1/"><img src="/uploads/1.jpg" alt="样例"></a>
                </article>
              </body>
            </html>
            """;

    @Test
    @DisplayName("提取表单 action、参数名和搜索/分类链接，忽略无关链接")
    void should_extract_real_search_structure() {
        String structure = SiteStructureExtractor.describe(HTML, "https://example.com/", 4000);

        assertTrue(structure.contains("https://example.com/search/"), structure);
        assertTrue(structure.contains("q(text)"), structure);
        assertTrue(structure.contains("cat(hidden)"), structure);
        assertTrue(structure.contains("/category/demo/"), structure);
        assertTrue(!structure.contains("/about"), structure);
        assertTrue(structure.contains("/post/sample-1/"), structure);
        assertTrue(structure.contains("图片来源发现"), structure);
    }
}
