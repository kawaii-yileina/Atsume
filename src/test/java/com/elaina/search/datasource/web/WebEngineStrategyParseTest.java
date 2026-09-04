package com.elaina.search.datasource.web;

import java.util.List;

import com.elaina.search.config.CrawlerProperties;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 引擎策略解析单元测试：使用固定 HTML fixture，不发真实 HTTP 请求（编码要求 §8.1）
 * <p>parse 为 protected，测试类与策略同包可直接调用；抓取安全骨架（fetchWithProtection）
 * 由白名单/重定向相关测试与线上监控覆盖，此处专注解析正确性与页面结构变化的兜底行为。</p>
 *
 * @author elaina
 */
class WebEngineStrategyParseTest {

    private CrawlerProperties crawlerProperties;

    @BeforeEach
    void setUp() {
        crawlerProperties = new CrawlerProperties();
    }

    @Test
    @DisplayName("Bing 解析：b_algo 卡片 → 标题/摘要/链接映射为统一 WebResult")
    void should_parse_bing_results() {
        String html = """
                <html><body><ol>
                  <li class="b_algo">
                    <h2><a href="https://example.com/spring-boot">Spring Boot 教程</a></h2>
                    <div class="b_caption"><p>这是一份 Spring Boot 入门摘要</p></div>
                  </li>
                  <li class="b_algo">
                    <h2><a href="https://example.com/es">ES 教程</a></h2>
                    <div class="b_caption"><p>Elasticsearch 实战摘要</p></div>
                  </li>
                </ol></body></html>
                """;
        BingEngineStrategy strategy = new BingEngineStrategy(crawlerProperties);
        List<WebResult> results = strategy.parse(Jsoup.parse(html), 10);

        assertEquals(2, results.size());
        assertEquals("bing", results.get(0).source());
        assertEquals("Spring Boot 教程", results.get(0).title());
        assertEquals("https://example.com/spring-boot", results.get(0).url());
        assertEquals("这是一份 Spring Boot 入门摘要", results.get(0).snippet());
    }

    @Test
    @DisplayName("百度解析：c-container 卡片可解析，缺 h3 链接的卡片被跳过")
    void should_parse_baidu_results_and_skip_invalid_cards() {
        String html = """
                <html><body><div id="content_left">
                  <div class="c-container">
                    <h3><a href="https://www.baidu.com/link?url=abc">聚合搜索方案</a></h3>
                    <div class="c-abstract">聚合搜索方案摘要内容</div>
                  </div>
                  <div class="c-container">
                    <span>无标题链接的异常卡片</span>
                  </div>
                </div></body></html>
                """;
        BaiduEngineStrategy strategy = new BaiduEngineStrategy(crawlerProperties);
        List<WebResult> results = strategy.parse(Jsoup.parse(html), 10);

        assertEquals(1, results.size());
        assertEquals("baidu", results.get(0).source());
        assertEquals("聚合搜索方案", results.get(0).title());
        assertEquals("聚合搜索方案摘要内容", results.get(0).snippet());
    }

    @Test
    @DisplayName("搜狗解析：vrwrap 卡片 → 统一结果")
    void should_parse_sogou_results() {
        String html = """
                <html><body>
                  <div class="vrwrap">
                    <h3><a href="/link?url=xyz">搜狗结果标题</a></h3>
                    <div class="str-text-info">搜狗摘要文本</div>
                  </div>
                </body></html>
                """;
        SogouEngineStrategy strategy = new SogouEngineStrategy(crawlerProperties);
        List<WebResult> results = strategy.parse(Jsoup.parse(html), 10);

        assertEquals(1, results.size());
        assertEquals("sogou", results.get(0).source());
        assertEquals("搜狗结果标题", results.get(0).title());
    }

    @Test
    @DisplayName("limit 截断：超出条数上限时截断")
    void should_limit_result_size() {
        StringBuilder cards = new StringBuilder("<html><body>");
        for (int i = 0; i < 20; i++) {
            cards.append("<li class=\"b_algo\"><h2><a href=\"https://e.com/").append(i)
                    .append("\">标题").append(i).append("</a></h2></li>");
        }
        cards.append("</body></html>");
        Document doc = Jsoup.parse(cards.toString());
        BingEngineStrategy strategy = new BingEngineStrategy(crawlerProperties);
        List<WebResult> results = strategy.parse(doc, 5);
        assertEquals(5, results.size());
    }

    @Test
    @DisplayName("页面结构变化兜底：选择器全部失配时优雅返回空集")
    void should_return_empty_list_when_page_structure_changed() {
        Document doc = Jsoup.parse("<html><body><div>完全陌生的页面结构</div></body></html>");
        BingEngineStrategy bing = new BingEngineStrategy(crawlerProperties);
        BaiduEngineStrategy baidu = new BaiduEngineStrategy(crawlerProperties);
        assertTrue(bing.parse(doc, 10).isEmpty());
        assertTrue(baidu.parse(doc, 10).isEmpty());
    }
}
