package com.elaina.search.datasource.web.engine;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.web.AbstractWebEngineStrategy;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Google 网页搜索策略。Google 对匿名请求较敏感，优先使用浏览器渲染，
 * 浏览器不可用或未取到结果时再回退 HTTP。
 *
 * @author elaina
 */
@Component
public class GoogleEngineStrategy extends AbstractWebEngineStrategy {

    private static final String SEARCH_URL = "https://www.google.com/search?q=";

    public GoogleEngineStrategy(CrawlerProperties crawlerProperties) {
        this(crawlerProperties, null);
    }

    @Autowired
    public GoogleEngineStrategy(CrawlerProperties crawlerProperties,
                                BrowserPageFetcher browserPageFetcher) {
        super(crawlerProperties, browserPageFetcher);
    }

    @Override
    public String engine() {
        return "google";
    }

    @Override
    protected boolean browserFirst() {
        return true;
    }

    @Override
    protected String buildSearchUrl(String keyword) {
        return SEARCH_URL + encode(keyword) + "&num=20&hl=zh-CN&gl=cn&pws=0";
    }

    @Override
    protected List<WebResult> parse(Document document, int limit) {
        Elements cards = document.select("div.MjjYud");
        if (cards.isEmpty()) {
            cards = document.select("div.g");
        }
        if (cards.isEmpty()) {
            cards = document.select("div.tF2Cxc");
        }
        List<WebResult> results = new ArrayList<>();
        for (Element card : cards) {
            if (isAd(card)) {
                continue;
            }
            Element titleNode = card.selectFirst("h3");
            Element link = titleNode == null ? null : titleNode.closest("a");
            if (link == null) {
                link = card.selectFirst("a[href]");
            }
            if (link == null) {
                continue;
            }
            String title = text(titleNode);
            if (title.isBlank()) {
                title = text(link);
            }
            String url = unwrap(link.attr("href"));
            if (title.isBlank() || url.isBlank()) {
                continue;
            }
            Element snippet = card.selectFirst(".VwiC3b, .IsZvec, .aCOpRe");
            results.add(build(title, text(snippet), url, 180));
            if (results.size() >= limit) {
                break;
            }
        }
        return limit(results, limit);
    }

    private boolean isAd(Element card) {
        if (!card.select("[data-text-ad], [aria-label='广告'], [aria-label='Ad']").isEmpty()) {
            return true;
        }
        String text = card.text();
        return text.contains("广告") || text.contains("赞助") || text.contains("Sponsored");
    }

    private String unwrap(String href) {
        if (href == null || href.isBlank()) {
            return "";
        }
        int marker = href.indexOf("/url?");
        if (marker >= 0) {
            String query = href.substring(marker + 5);
            for (String part : query.split("&")) {
                if (part.startsWith("q=") || part.startsWith("url=")) {
                    String value = part.substring(part.indexOf('=') + 1);
                    try {
                        String decoded = URLDecoder.decode(value, StandardCharsets.UTF_8);
                        if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                            return decoded;
                        }
                    } catch (RuntimeException ignored) {
                        // 保留原始链接，由上层处理
                    }
                }
            }
        }
        if (href.startsWith("//")) {
            return "https:" + href;
        }
        return href;
    }
}
