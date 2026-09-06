package com.elaina.search.datasource.web;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.CrawlerProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.utils.NetUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 搜索引擎策略基类（模板方法模式）
 * <p>模板固化"构建 URL → 带安全防护抓取 → 解析"的骨架，子类只实现差异步骤
 * （buildSearchUrl / parse），超时、UA、SSRF 白名单、重定向控制统一在本类处理。</p>
 *
 * <p><b>SSRF 防护（编码要求 §6.2 红线）：</b></p>
 * <ul>
 *   <li>用户输入只能作为 query 参数（强制 URL 编码），不允许拼成完整 URL；</li>
 *   <li>访问域名限定白名单，禁用自动重定向，手动校验每一跳的目标域名；</li>
 *   <li>超时熔断 + 响应体限长，防慢速与超大响应拖垮线程池。</li>
 * </ul>
 *
 * @author elaina
 */
@Slf4j
@RequiredArgsConstructor
public abstract class AbstractWebEngineStrategy implements WebEngineStrategy {

    /**
     * 允许访问的引擎域名白名单（新增引擎时在此登记，属显式安全变更）
     */
    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "cn.bing.com", "www.bing.com",
            "www.baidu.com",
            "www.sogou.com"
    );

    protected final CrawlerProperties crawlerProperties;

    /**
     * 模板方法：final 防止子类绕过安全骨架
     */
    @Override
    public final List<WebResult> search(String keyword, int limit) {
        String url = buildSearchUrl(keyword);
        Document document = fetchWithProtection(url, crawlerProperties.getMaxRedirects());
        return parse(document, limit);
    }

    /**
     * 构建搜索 URL（子类只允许使用 encode 辅助方法拼接 query）
     */
    protected abstract String buildSearchUrl(String keyword);

    /**
     * 解析结果页文档为统一 WebResult
     */
    protected abstract List<WebResult> parse(Document document, int limit);

    /**
     * query 参数编码：用户输入进入 URL 的唯一合法通道
     */
    protected final String encode(String keyword) {
        return URLEncoder.encode(keyword == null ? "" : keyword, StandardCharsets.UTF_8);
    }

    /**
     * 带防护的抓取：白名单校验 + 手动重定向（每跳重新校验）
     */
    private Document fetchWithProtection(String url, int remainingRedirects) {
        validateUrl(url);
        Connection.Response response;
        try {
            response = Jsoup.connect(url)
                    .timeout(crawlerProperties.getTimeoutMillis())
                    .maxBodySize(crawlerProperties.getMaxBodySize())
                    .userAgent(crawlerProperties.getUserAgent())
                    .followRedirects(false)
                    .ignoreHttpErrors(true)
                    .execute();
        } catch (IOException e) {
            log.warn("engine {} fetch failed, url={}", engine(), NetUtils.maskUrl(url), e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "引擎数据获取异常");
        }

        // 手动重定向：每一跳的目标域名都必须再次通过白名单校验；
        // 白名单内站点的 http 跳转（如搜狗 302 到 http）强制升级为 https 后跟随
        int status = response.statusCode();
        if (status >= 300 && status < 400) {
            String location = response.header("Location");
            if (location != null && remainingRedirects > 0) {
                String nextUrl = URI.create(url).resolve(location).toString();
                nextUrl = upgradeToHttpsIfWhitelisted(nextUrl);
                return fetchWithProtection(nextUrl, remainingRedirects - 1);
            }
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "引擎重定向超限");
        }
        if (status != 200) {
            log.warn("engine {} respond http {}", engine(), status);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "引擎响应异常");
        }
        try {
            return response.parse();
        } catch (IOException e) {
            log.warn("engine {} parse failed", engine(), e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "引擎数据解析异常");
        }
    }

    /**
     * 白名单内站点的 http 地址升级为 https（跟随重定向时使用，仍走白名单校验）
     */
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
     * URL 白名单校验：scheme 必须是 https，host 必须在白名单内
     */
    private void validateUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "非法引擎地址");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme();
        String host = uri.getHost() == null ? "" : uri.getHost();
        if (!"https".equals(scheme) || !ALLOWED_HOSTS.contains(host)) {
            // 出现该告警说明代码试图访问白名单外域名，属严重安全问题需立即排查
            log.error("engine url blocked by whitelist, engine={}, host={}", engine(), host);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "引擎地址不在白名单内");
        }
    }

    /**
     * 提取元素文本的安全方法（null 与缺失选择器统一返回空串）
     */
    protected final String text(Element element) {
        return element == null ? "" : element.text();
    }

    /**
     * 摘要截断（两行展示上限）
     */
    protected final String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text == null ? "" : text;
        }
        return text.substring(0, maxLength) + "...";
    }

    /**
     * 便捷构造统一结果
     */
    protected final WebResult build(String title, String snippet, String url, int snippetLimit) {
        return new WebResult(truncate(title, 120), truncate(snippet, snippetLimit), url, engine());
    }

    /**
     * 解析结果数量守卫（循环跳出用）
     */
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
