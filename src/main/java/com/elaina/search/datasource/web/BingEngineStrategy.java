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
 * 必应网页搜索策略
 * 页面结构：结果列表 li.b_algo，标题在 h2 > a，摘要在 .b_caption p。
 * 页面结构变更是常态，解析失败应优雅返回空集而不是拖垮聚合（上层有降级）。
 *
 * @author elaina
 */
@Component
public class BingEngineStrategy extends AbstractWebEngineStrategy {

    private static final String SEARCH_URL = "https://cn.bing.com/search?q=";

    public BingEngineStrategy(CrawlerProperties crawlerProperties) {
        this(crawlerProperties, null);
    }

    @Autowired
    public BingEngineStrategy(CrawlerProperties crawlerProperties,
                              BrowserPageFetcher browserPageFetcher) {
        super(crawlerProperties, browserPageFetcher);
    }

    @Override
    public String engine() {
        return "bing";
    }

    @Override
    protected String buildSearchUrl(String keyword) {
        return SEARCH_URL + encode(keyword);
    }

    @Override
    protected List<WebResult> parse(Document document, int limit) {
        Elements cards = document.select("li.b_algo");
        List<WebResult> results = new ArrayList<>();
        for (Element card : cards) {
            Element link = card.selectFirst("h2 > a");
            if (link == null) {
                continue;
            }
            String title = text(link);
            String url = link.attr("href");
            if (title.isBlank() || url.isBlank()) {
                continue;
            }
            Element snippetNode = card.selectFirst(".b_caption p");
            results.add(build(title, text(snippetNode), url, 160));
            if (results.size() >= limit) {
                break;
            }
        }
        return limit(results, limit);
    }
}
