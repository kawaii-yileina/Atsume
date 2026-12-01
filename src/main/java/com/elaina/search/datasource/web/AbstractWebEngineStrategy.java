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
import com.elaina.search.utils.http.policy.RedirectPolicy;
import com.elaina.search.utils.http.policy.RedirectRunner;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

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
        return search(keyword, limit, WebEngineRequest.empty());
    }

    @Override
    public final List<WebResult> search(String keyword, int limit, WebEngineRequest request) {
        WebEngineRequest safeRequest = request == null ? WebEngineRequest.empty() : request;
        String url = buildSearchUrl(keyword);
        boolean browserAttempted = false;
        // 少数引擎的搜索结果必须由浏览器渲染才能拿到，标记 browserFirst 的引擎优先走浏览器。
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
        // 常规引擎先走轻量 HTTP；只有结果为空且尚未用过浏览器时才回退，
        // 避免同一个查询让浏览器跑两次。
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
        URI start = validateUrl(url);
        RedirectRunner.Outcome<Connection.Response> outcome;
        try {
            outcome = RedirectRunner.follow(start, RedirectPolicy.of(remainingRedirects),
                    this::validateRedirectTarget,
                    (uri, hop, previousStatus) -> {
                        Connection.Response response = connect(uri, request);
                        return new RedirectRunner.Response<>(response.statusCode(),
                                RedirectPolicy.isRedirect(response.statusCode())
                                        ? response.header("Location") : null,
                                response);
                    });
        } catch (IOException e) {
            log.warn("engine {} fetch failed, url={}", engine(), NetUtils.maskUrl(url), e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎数据获取异常");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎数据获取被中断");
        }

        Connection.Response response = outcome.response().body();
        String finalUrl = outcome.uri().toString();
        int status = response.statusCode();
        if (RedirectPolicy.isRedirect(status)) {
            // 达到跳数上限或 3xx 没有 Location，都按异常处理，不能把跳转页当搜索结果
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎重定向异常");
        }
        if (status == 401 || status == 403 || status == 429 || status == 503) {
            if (isChallengeResponse(response)) {
                recordChallenge(finalUrl, request);
                log.warn("engine {} respond http {}, challenge page detected", engine(), status);
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
            }
            // 防盗链、限流和普通权限错误也会返回这些状态，不能一律当成验证页。
            log.warn("engine {} respond http {}, not a challenge page", engine(), status);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "搜索引擎响应异常（HTTP " + status + "）");
        }
        if (status != 200) {
            log.warn("engine {} respond http {}", engine(), status);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎响应异常");
        }
        try {
            Document document = response.parse();
            if (BrowserChallengeDetector.isChallenge(document)) {
                recordChallenge(finalUrl, request);
                log.warn("engine challenge page detected, engine={}, url={}",
                        engine(), NetUtils.maskUrl(finalUrl));
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "搜索引擎需要人工验证");
            }
            return document;
        } catch (IOException e) {
            log.warn("engine {} parse failed", engine());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "搜索引擎数据解析异常");
        }
    }

    /**
     * 发起一跳请求。重定向由 {@link RedirectRunner} 统一控制，这里只负责把
     * 超时、UA、Cookie 等请求细节拼上去。
     */
    private Connection.Response connect(URI uri, WebEngineRequest request) throws IOException {
        Connection connection = Jsoup.connect(uri.toString())
                .timeout(crawlerProperties.getTimeoutMillis())
                .maxBodySize(crawlerProperties.getMaxBodySize())
                .userAgent(userAgent(request))
                .followRedirects(false)
                .ignoreHttpErrors(true);
        // 每一跳按目标主机取 Cookie：跳转到第三方站点时不能带上验证站点的登录态。
        String cookie = request.cookieHeader(uri.getHost());
        if (isSafeHeaderValue(cookie)) {
            connection.header("Cookie", cookie);
        }
        return connection.execute();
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

    /**
     * 只有响应体确实是验证页时才当作人机验证。
     *
     * 401/403/429/503 也可能来自防盗链、限流或普通权限错误，不能仅凭状态码记录挑战。
     */
    private boolean isChallengeResponse(Connection.Response response) {
        String contentType = response.contentType() == null ? ""
                : response.contentType().toLowerCase(java.util.Locale.ROOT);
        if (!(contentType.contains("html") || contentType.startsWith("text/"))) {
            return false;
        }
        try {
            return BrowserChallengeDetector.isChallenge(Jsoup.parse(response.body()));
        } catch (RuntimeException e) {
            return false;
        }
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

    /**
     * 只允许 https + 固定搜索引擎主机。
     *
     * 这里跳过公网地址检查，是因为目标完全由各引擎子类硬编码，不接收用户输入；
     * 但仍然统一走 {@link UrlSafety}，避免以后新增引擎时忘记校验。
     */
    private URI validateUrl(String url) {
        UrlPolicy policy = UrlPolicy.builder(UrlMessages.of("请求地址")
                        .withMalformed("非法请求地址")
                        .withScheme("请求地址不在白名单内")
                        .withHostNotAllowed("请求地址不在白名单内"))
                .httpsOnly()
                .skipPublicAddressCheck()
                .hostRule(ALLOWED_HOSTS::contains)
                .build();
        try {
            return UrlSafety.require(url, policy);
        } catch (UrlRejectedException e) {
            log.error("engine url blocked by whitelist, engine={}, reason={}", engine(), e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, e.getMessage());
        }
    }

    /**
     * 重定向目标：能升级成 https 的搜索引擎主机先升级，再走同一套校验。
     */
    private URI validateRedirectTarget(URI next) {
        String upgraded = upgradeToHttpsIfWhitelisted(next.toString());
        return validateUrl(upgraded);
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
