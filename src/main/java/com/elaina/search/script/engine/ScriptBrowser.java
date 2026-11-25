package com.elaina.search.script.engine;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;

import lombok.extern.slf4j.Slf4j;
import org.graalvm.polyglot.HostAccess;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 脚本可用的浏览器能力：把播放页交给本机 Chrome 渲染后读取结果。
 *
 * 有些站点把视频地址交给 WASM/JS 动态写进 video 标签，静态 HTML 里只有加密串。
 * 这里只暴露两个受控方法，不把整个浏览器或 DOM 交给脚本：
 * renderHtml 返回渲染后的 HTML，videoSrc 直接返回 video/source 的地址。
 *
 * 调用会启动一次本机 Chrome，成本约 3 秒；脚本应只在静态解析失败时使用。
 *
 * @author elaina
 */
@Slf4j
public class ScriptBrowser {

    private final BrowserPageFetcher fetcher;

    private final Set<String> allowedHosts;

    private final List<String> challengeIgnoreSelectors;

    private final List<String> challengeIgnoreText;

    /** 当前脚本执行所属的验证码收集器，用于把“需要人工验证”传给播放源探测。 */
    private final CaptchaChallengeCollector challengeCollector;

    private final String sourceName;

    public ScriptBrowser(BrowserPageFetcher fetcher, List<String> allowedHosts,
                         List<String> challengeIgnoreSelectors, List<String> challengeIgnoreText) {
        this(fetcher, allowedHosts, challengeIgnoreSelectors, challengeIgnoreText, null, "script");
    }

    public ScriptBrowser(BrowserPageFetcher fetcher, List<String> allowedHosts,
                         List<String> challengeIgnoreSelectors, List<String> challengeIgnoreText,
                         CaptchaChallengeCollector challengeCollector,
                         String sourceName) {
        this.fetcher = fetcher;
        this.allowedHosts = allowedHosts == null ? Set.of()
                : allowedHosts.stream()
                        .filter(host -> host != null && !host.isBlank())
                        .map(host -> host.toLowerCase(Locale.ROOT))
                        .collect(Collectors.toSet());
        this.challengeIgnoreSelectors = challengeIgnoreSelectors == null
                ? List.of() : List.copyOf(challengeIgnoreSelectors);
        this.challengeIgnoreText = challengeIgnoreText == null
                ? List.of() : List.copyOf(challengeIgnoreText);
        this.challengeCollector = challengeCollector;
        this.sourceName = sourceName == null || sourceName.isBlank() ? "script" : sourceName;
    }

    /**
     * 用本机 Chrome 渲染页面并返回 HTML。地址必须命中脚本 allowedHosts，且不能是内网。
     * 浏览器不可用时返回空串，让脚本继续走静态解析或明确失败，不抛异常中断整次搜索。
     */
    @HostAccess.Export
    public String renderHtml(String url) {
        String checked = checkUrl(url);
        if (checked == null || fetcher == null || !fetcher.available()) {
            return "";
        }
        String html = fetcher.fetchHtml(checked, challengeIgnoreSelectors, challengeIgnoreText);
        if (html == null) {
            // 渲染后仍然被判定为验证页：记录一次挑战，让播放源探测把来源标记为“需要验证”。
            // 这里不抛异常，脚本仍可继续走自己的兜底逻辑，避免一次验证把整个脚本中断。
            if (fetcher.wasLastChallenge()) {
                recordChallenge(checked);
            }
            return "";
        }
        return html;
    }

    /**
     * 渲染播放页并读取 video/source 的 src；只返回 http(s) 直链。
     * 浏览器不可用、没有 video 标签或仍是 blob: 地址时返回空串。
     */
    @HostAccess.Export
    public String videoSrc(String url) {
        String html = renderHtml(url);
        if (html.isBlank()) {
            return "";
        }
        Document document = Jsoup.parse(html);
        String src = firstHttpSrc(document.selectFirst("video[src]"));
        if (src.isEmpty()) {
            src = firstHttpSrc(document.selectFirst("video source[src]"));
        }
        if (src.isEmpty()) {
            src = firstHttpSrc(document.selectFirst("source[src]"));
        }
        if (!src.isEmpty() && checkUrl(src) == null) {
            // 页面本身在 allowedHosts 内，但 video 的 CDN 可能不在；脚本必须把最终
            // 媒体域名写进 allowedHosts，否则这里不返回地址，避免脚本绕过白名单。
            log.warn("script browser video src rejected, host={}", hostOf(src));
            return "";
        }
        if (!src.isEmpty()) {
            log.info("script browser video src resolved, host={}", hostOf(url));
        }
        return src;
    }

    private String firstHttpSrc(Element element) {
        if (element == null) {
            return "";
        }
        String src = element.attr("src").trim();
        return src.startsWith("http://") || src.startsWith("https://") ? src : "";
    }

    private void recordChallenge(String url) {
        if (challengeCollector == null) {
            return;
        }
        challengeCollector.add(new CaptchaChallengeVO(UUID.randomUUID().toString(),
                sourceName, url, null, "PENDING"));
        log.info("script browser challenge recorded, source={}, host={}",
                sourceName, hostOf(url));
    }

    private String checkUrl(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            return UrlSafety.require(url, browserPolicy()).toString();
        } catch (UrlRejectedException e) {
            log.warn("script browser url rejected, reason={}", e.getMessage());
            return null;
        }
    }

    /**
     * 浏览器回退策略：只允许全局白名单主机，且必须是公网地址。
     */
    private UrlPolicy browserPolicy() {
        return UrlPolicy.builder(UrlMessages.of("脚本浏览器地址"))
                .hostRule(host -> NetUtils.hostAllowed(host, allowedHosts))
                .build();
    }

    private String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (RuntimeException e) {
            return "invalid";
        }
    }
}
