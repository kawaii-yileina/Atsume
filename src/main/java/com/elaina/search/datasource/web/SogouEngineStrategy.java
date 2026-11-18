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
 * 搜狗网页搜索策略
 * 页面结构：结果容器 div.vrwrap / div.rb，标题在 h3 > a，摘要在 .str-text-info 等节点。
 *
 * @author elaina
 */
@Component
public class SogouEngineStrategy extends AbstractWebEngineStrategy {

    private static final String SEARCH_URL = "https://www.sogou.com/web?query=";

    public SogouEngineStrategy(CrawlerProperties crawlerProperties) {
        this(crawlerProperties, null);
    }

    @Autowired
    public SogouEngineStrategy(CrawlerProperties crawlerProperties,
                               BrowserPageFetcher browserPageFetcher) {
        super(crawlerProperties, browserPageFetcher);
    }

    @Override
    public String engine() {
        return "sogou";
    }

    @Override
    protected String buildSearchUrl(String keyword) {
        return SEARCH_URL + encode(keyword);
    }

    @Override
    protected List<WebResult> parse(Document document, int limit) {
        Elements cards = document.select("div.vrwrap");
        if (cards.isEmpty()) {
            cards = document.select("div.rb");
        }
        List<WebResult> results = new ArrayList<>();
        for (Element card : cards) {
            Element link = card.selectFirst("h3 > a");
            if (link == null) {
                continue;
            }
            String title = text(link);
            String url = link.absUrl("href");
            if (url.isBlank()) {
                url = link.attr("href");
            }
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
     * 摘要多候选选择器
     */
    private String extractSnippet(Element card) {
        String[] selectors = {".str-text-info", ".str_info", ".space-txt", "p.str_info"};
        for (String selector : selectors) {
            Element node = card.selectFirst(selector);
            if (node != null && !node.text().isBlank()) {
                return node.text();
            }
        }
        return "";
    }
}
