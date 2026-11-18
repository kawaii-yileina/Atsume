package com.elaina.search.datasource.web;

import com.elaina.search.datasource.web.engine.WebEngineRequest;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.web.browser.BrowserChallengeDetector;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
import com.elaina.search.utils.http.NetUtils;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 搜索引擎抓取模板，统一处理 URL 校验、超时、重定向、Cookie 和验证码挑战。
 *
 * @author elaina
 */
@Slf4j
public abstract class AbstractWebEngineStrategy implements WebEngineStrategy {

    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "cn.bing.com", "www.bing.com",
            "www.baidu.com",
            "www.sogou.com",
            "www.google.com", "google.com", "www.google.com.hk", "consent.google.com"
    );

    protected final CrawlerProperties crawlerProperties;

    protected final BrowserPageFetcher browserPageFetcher;

    protected AbstractWebEngineStrategy(CrawlerProperties crawlerProperties) {
        this(crawlerProperties, null);
    }

    protected AbstractWebEngineStrategy(CrawlerProperties crawlerProperties,
                                        BrowserPageFetcher browserPageFetcher) {
        this.crawlerProperties = crawlerProperties;
        this.browserPageFetcher = browserPageFetcher;
    }

    @Override
    public final List<WebResult> search(String keyword, int limit) {
        return search(keyword, limit, WebEngineRequest.anonymous());
    }

    @Override
    public final List<WebResult> search(String keyword, int limit, WebEngineRequest request) {
        WebEngineRequest safeRequest = request == null ? WebEngineRequest.anonymous() : request;
        String url = buildSearchUrl(keyword);
        boolean browserAttempted = false;
        if (browserFirst() && browserPageFetcher != null && browserPageFetcher.available()) {
            browserAttempted = true;
            try {
                Document rendered = fetchWithBrowser(url, safeRequest);
                if (rendered != null) {
                    List<WebResult> renderedResults = parse(rendered, limit);
                    if (!renderedResults.isEmpty()) {
                        return renderedResults;
                    }
                }
            } catch (RuntimeException e) {
                log.warn("browser first failed, engine={}, url={}",
                        engine(), NetUtils.maskUrl(url));
            }
        }
        Document document = fetchWithProtection(url, crawlerProperties.getMaxRedirects(), safeRequest);
        List<WebResult> results = parse(document, limit);
        if (results.isEmpty() && !browserAttempted
                && browserPageFetcher != null && browserPageFetcher.available()) {
            try {
                Document rendered = fetchWithBrowser(url, safeRequest);
                if (rendered != null) {
                    results = parse(rendered, limit);
                }
            } catch (RuntimeException e) {
                log.warn("browser fallback failed, engine={}, url={}",
                        engine(), NetUtils.maskUrl(url));
            }
        }
        return results;
    }

    protected boolean browserFirst() {
        return false;
    }

    protected abstract String buildSearchUrl(String keyword);

    protected abstract List<WebResult> parse(Document document, int limit);

    protected final String encode(String keyword) {
        return URLEncoder.encode(keyword == null ? "" : keyword, StandardCharsets.UTF_8);
    }

    private Document fetchWithProtection(String url, int remainingRedirects,
                                         WebEngineRequest request) {
        validateUrl(url);
        Connection connection = Jsoup.connect(url)
                .timeout(crawlerProperties.getTimeoutMillis())
                .maxBodySize(crawlerProperties.getMaxBodySize())
                .userAgent(userAgent(request))
                .followRedirects(false)
                .ignoreHttpErrors(true);
        if (request.hasSession() && isSafeHeaderValue(request.cookieHeader())) {
            connection.header("Cookie", request.cookieHeader());
        }
        Connection.Response response;
        try {
            response = connection.execute();
        } catch (IOException e) {
            log.warn("engine {} fetch failed, url={}", engine(), NetUtils.maskUrl(url), e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎数据获取异常");
        }

        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            String location = response.header("Location");
            if (location != null && remainingRedirects > 0) {
                String nextUrl = URI.create(url).resolve(location).toString();
                nextUrl = upgradeToHttpsIfWhitelisted(nextUrl);
                return fetchWithProtection(nextUrl, remainingRedirects - 1, request);
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎重定向异常");
        }
        if (status == 401 || status == 403 || status == 429 || status == 503) {
            recordChallenge(url, request);
            log.warn("engine {} respond http {}, challenge recorded", engine(), status);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
        }
        if (status != 200) {
            log.warn("engine {} respond http {}", engine(), status);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎响应异常");
        }
        try {
            Document document = response.parse();
            if (BrowserChallengeDetector.isChallenge(document)) {
                recordChallenge(url, request);
                log.warn("engine challenge page detected, engine={}, url={}",
                        engine(), NetUtils.maskUrl(url));
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
            }
            return document;
        } catch (IOException e) {
            log.warn("engine {} parse failed", engine());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎数据解析异常");
        }
    }

    protected Document fetchWithBrowser(String url, WebEngineRequest request) {
        Document rendered = browserPageFetcher.fetch(url);
        if (rendered == null) {
            if (browserPageFetcher.wasLastChallenge()) {
                recordChallenge(url, request);
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
            }
            return null;
        }
        if (BrowserChallengeDetector.isChallenge(rendered)) {
            recordChallenge(url, request);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
        }
        return rendered;
    }

    private String userAgent(WebEngineRequest request) {
        if (request.userAgent() != null && !request.userAgent().isBlank()
                && isSafeHeaderValue(request.userAgent())) {
            return request.userAgent();
        }
        return crawlerProperties.getUserAgent();
    }

    private boolean isSafeHeaderValue(String value) {
        return value != null && value.indexOf('\r') < 0 && value.indexOf('\n') < 0;
    }

    private void recordChallenge(String url, WebEngineRequest request) {
        if (request == null || !request.canPromptCaptcha()) {
            log.info("engine challenge requires login for manual captcha, engine={}, url={}",
                    engine(), NetUtils.maskUrl(url));
            return;
        }
        request.challenges().add(new CaptchaChallengeVO(UUID.randomUUID().toString(), engine(),
                url, null, "PENDING"));
    }

    private String upgradeToHttpsIfWhitelisted(String url) {
        URI uri = URI.create(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme();
        String host = uri.getHost() == null ? "" : uri.getHost();
        if ("http".equals(scheme) && ALLOWED_HOSTS.contains(host)) {
            return "https://" + host + (uri.getRawPath() == null ? "" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        }
        return url;
    }

    private void validateUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "非法请求地址");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme();
        String host = uri.getHost() == null ? "" : uri.getHost();
        if (!"https".equals(scheme) || !ALLOWED_HOSTS.contains(host)) {
            log.error("engine url blocked by whitelist, engine={}, host={}", engine(), host);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "请求地址不在白名单内");
        }
    }

    protected final String text(Element element) {
        return element == null ? "" : element.text();
    }

    protected final String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text == null ? "" : text;
        }
        return text.substring(0, maxLength) + "...";
    }

    protected final WebResult build(String title, String snippet, String url, int snippetLimit) {
        return new WebResult(truncate(title, 120), truncate(snippet, snippetLimit), url, engine());
    }

    protected final List<WebResult> limit(List<WebResult> results, int limit) {
        List<WebResult> safe = new ArrayList<>();
        for (WebResult result : results) {
            if (safe.size() >= limit) {
                break;
            }
            safe.add(result);
        }
        return safe;
    }
}
