package com.elaina.search.datasource.web;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 百度网页搜索策略
 * 页面结构：结果容器 div.c-container（历史选择器 div.result 亦尝试），
 * 标题在 h3 > a，摘要类名多变（c-abstract / content-right 等），采用多候选选择器兜底。
 *
 * 注意：百度返回的 href 是百度跳转链接（www.baidu.com/link?url=...），
 * 展示时可直接使用，点击后由百度 302 到真实站点；不在后端解链，避免额外请求。
 *
 * @author elaina
 */
@Component
public class BaiduEngineStrategy extends AbstractWebEngineStrategy {

    private static final String SEARCH_URL = "https://www.baidu.com/s?wd=";

    public BaiduEngineStrategy(CrawlerProperties crawlerProperties) {
        this(crawlerProperties, null);
    }

    @Autowired
    public BaiduEngineStrategy(CrawlerProperties crawlerProperties,
                               BrowserPageFetcher browserPageFetcher) {
        super(crawlerProperties, browserPageFetcher);
    }

    @Override
    public String engine() {
        return "baidu";
    }

    @Override
    protected String buildSearchUrl(String keyword) {
        return SEARCH_URL + encode(keyword);
    }

    @Override
    protected List<WebResult> parse(Document document, int limit) {
        // 兼容两代页面结构的选择器
        Elements cards = document.select("div#content_left > div.c-container");
        if (cards.isEmpty()) {
            cards = document.select("div.result");
        }
        List<WebResult> results = new ArrayList<>();
        for (Element card : cards) {
            Element link = card.selectFirst("h3 > a");
            if (link == null) {
                continue;
            }
            String title = text(link);
            String url = link.attr("href");
            if (title.isBlank() || url.isBlank()) {
                continue;
            }
            results.add(build(title, extractSnippet(card), url, 160));
            if (results.size() >= limit) {
                break;
            }
        }
        return limit(results, limit);
    }

    /**
     * 摘要多候选选择器：百度摘要类名频繁调整，依次尝试
     */
    private String extractSnippet(Element card) {
        String[] selectors = {".c-abstract", "[class*=content-right]", ".c-span-last"};
        for (String selector : selectors) {
            Element node = card.selectFirst(selector);
            if (node != null && !node.text().isBlank()) {
                return node.text();
            }
        }
        return "";
    }
}
