package com.elaina.search.script.doctor.probe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 图片来源发现测试：阅读器内嵌 JSON、正文图片、懒加载、广告与推荐都要区分开。
 *
 * @author elaina
 */
class ImageSourceAnalyzerTest {

    private static final String READER_PAGE = """
            <html><body>
              <header><img class="custom-logo" src="/logo.png" width="120" height="40"></header>
              <section class="mrc-reader" data-total="3">
                <div class="mrc-paged"><img alt="" decoding="async" draggable="false"></div>
                <script class="mrc-data" type="application/json">
                ["https://cdn.example.com/a.webp","https://cdn.example.com/b.webp","https://cdn.example.com/c.webp"]
                </script>
              </section>
              <aside class="sidebar">
                <a href="/other"><img src="https://media.example.com/other-cover.webp" alt="推荐文章"></a>
                <img src="https://ads.example.com/banner.gif" alt="Ad">
              </aside>
            </body></html>
            """;

    private static final String ARTICLE_PAGE = """
            <html><body>
              <nav><img src="https://example.com/icon-home.png"></nav>
              <article class="entry-content">
                <p>正文</p>
                <img src="/uploads/one.jpg">
                <img data-src="https://cdn.example.com/two.jpg">
                <img srcset="https://cdn.example.com/three.jpg 2x, https://cdn.example.com/three-small.jpg 1x">
              </article>
              <div class="related-posts">
                <img src="https://cdn.example.com/related-cover.jpg">
                <img src="https://cdn.example.com/related-cover-2.jpg">
              </div>
            </body></html>
            """;

    @Test
    @DisplayName("阅读器把图片放在内嵌 JSON 时，优先报告这个来源")
    void should_detect_embedded_json_images() {
        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(
                READER_PAGE, "https://example.com/post/1");

        assertTrue(result.groups().size() >= 1);
        ImageSourceAnalyzer.SourceGroup first = result.groups().get(0);
        assertEquals("内嵌 JSON", first.kind());
        assertEquals(3, first.imageCount());
        assertTrue(first.where().contains("mrc-data"), first.where());
        assertEquals(List.of("cdn.example.com"), first.hosts());
    }

    @Test
    @DisplayName("正文容器里的 img 单独成组，导航和推荐图不算进去")
    void should_detect_article_images() {
        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(
                ARTICLE_PAGE, "https://example.com/post/1");

        ImageSourceAnalyzer.SourceGroup article = result.groups().stream()
                .filter(group -> "正文图片".equals(group.kind()))
                .findFirst().orElseThrow();
        assertEquals(3, article.imageCount());
        assertTrue(article.hosts().containsAll(List.of("example.com", "cdn.example.com")),
                article.hosts().toString());
        assertTrue(result.nonContentImages() >= 2);
        assertTrue(result.hosts().containsKey("cdn.example.com"));
    }

    @Test
    @DisplayName("内嵌 JSON 的地址带转义斜杠时也能识别")
    void should_detect_escaped_json_urls() {
        String html = """
                <html><body><script type="application/json">
                ["https:\\/\\/cdn.example.com\\/a.webp","https:\\/\\/cdn.example.com\\/b.webp"]
                </script></body></html>
                """;

        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(html, "https://example.com/");

        assertEquals(1, result.groups().size());
        assertEquals(2, result.groups().get(0).imageCount());
    }

    @Test
    @DisplayName("脚本里的相对图片路径按页面地址补全")
    void should_resolve_relative_images_in_script() {
        String html = """
                <html><body><script type="application/json">
                ["/uploads/a.jpg","/uploads/b.jpg"]
                </script></body></html>
                """;

        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(
                html, "https://example.com/post/1");

        assertEquals(2, result.groups().get(0).imageCount());
        assertTrue(result.groups().get(0).samples().get(0)
                .startsWith("https://example.com/uploads/"), result.groups().get(0).samples().get(0));
    }

    @Test
    @DisplayName("公告和广告脚本里的图片数组不作为图集来源")
    void should_skip_ad_and_announcement_scripts() {
        String html = """
                <html><body>
                  <script id="lha-home-announcement-js-extra" type="application/json">
                  ["https://cdn.example.com/announce-1.jpg","https://cdn.example.com/announce-2.jpg"]
                  </script>
                </body></html>
                """;

        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(html, "https://example.com/");

        assertTrue(result.groups().isEmpty(), result.groups().toString());
    }

    @Test
    @DisplayName("没有任何成组图片时明确说明需要渲染")
    void should_explain_when_nothing_found() {
        String text = ImageSourceAnalyzer.analyze(
                "<html><body><div>空页面</div></body></html>", "https://example.com/").describe(2_000);

        assertTrue(text.contains("未找到成组的图片地址"), text);
    }

    @Test
    @DisplayName("全页只有广告和 logo 时，不把装饰图当图集")
    void should_not_report_decorations_as_gallery() {
        String html = """
                <html><body>
                  <header><img class="logo" src="/logo.png"></header>
                  <div class="ad-banner"><img src="https://ads.example.com/banner.jpg"></div>
                  <img class="avatar" src="https://example.com/avatar.jpg">
                </body></html>
                """;

        ImageSourceAnalyzer.Result result = ImageSourceAnalyzer.analyze(html, "https://example.com/");

        assertTrue(result.groups().stream().noneMatch(group -> "正文图片".equals(group.kind())));
        assertFalse(result.groups().stream()
                .flatMap(group -> group.samples().stream())
                .anyMatch(url -> url.contains("logo") || url.contains("avatar")));
    }
}
