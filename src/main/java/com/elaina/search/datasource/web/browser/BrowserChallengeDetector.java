package com.elaina.search.datasource.web.browser;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 识别人类验证、人机校验和异常流量拦截页。
 *
 * 判定原则是“宁可漏报，不要误报”：单独一个登录弹窗里的验证码组件、
 * 或标题里出现 CAPTCHA 一词，都不足以说明整页是验证页。只有页面缺少正常内容，
 * 并且同时命中多个独立信号（标题、交互文案、可见验证组件）时才拦截。
 *
 * @author elaina
 */
public final class BrowserChallengeDetector {

    private static final List<String> TITLE_SIGNALS = List.of(
            "captcha", "verify you are human", "unusual traffic", "robot check",
            "challenge platform", "请输入验证码", "安全验证", "人机验证", "滑动验证",
            "访问验证", "异常流量", "just a moment", "attention required");

    private static final List<String> TEXT_SIGNALS = List.of(
            "verify you are human", "unusual traffic", "robot check",
            "challenge platform", "请输入验证码", "安全验证", "人机验证", "滑动验证",
            "访问验证", "异常流量", "流量异常", "系统检测到异常",
            // 需要用户滑动、点选或按住才能继续的验证组件。
            "拖动滑块", "拖动下方滑块", "按住左边按钮", "请完成下方验证",
            "请完成验证", "点击按钮开始验证", "请依次点击", "滑动到最右",
            "拖动滑块完成拼图", "请按住滑块", "press & hold", "click to verify",
            "checking your browser", "正在检查您的浏览器", "enable javascript and cookies to continue");

    /**
     * 只有这些结构本身就能证明“整页是验证入口”，不依赖正文大小。
     *
     * 这里刻意不加入 `.g-recaptcha`、`#captcha-form` 等常见表单组件：
     * 它们经常出现在正常页面的登录/评论弹窗里，单独命中不能判定整页需要验证。
     */
    private static final String[] STRONG_PAGE_SELECTORS = {
            "form[action*=sorry]", "#challenge-form", "#challenge-running",
            "#cf-challenge-running", ".cf-browser-verification"
    };

    /**
     * 滑块、点选、Turnstile 等交互式验证组件。
     *
     * 这些组件必须“可见”才参与判定；隐藏的登录弹窗、模板节点不算证据。
     */
    private static final String[] INTERACTIVE_SELECTORS = {
            "#captcha-form", ".g-recaptcha",
            "iframe[src*=recaptcha]", "iframe[src*=captcha]",
            ".geetest_holder", ".geetest_panel", ".geetest_widget", ".geetest_slider",
            "#nc_1_wrapper", ".nc-container", ".nc_wrapper", "#nc_1_n1z",
            ".yidun", ".yidun_panel", ".yidun_intelli-tips",
            "#tcaptcha_iframe", ".tcaptcha", ".tcaptcha-transform",
            ".cf-turnstile", "iframe[src*=challenges.cloudflare.com]",
            "iframe[src*=hcaptcha.com]", "iframe[src*=geetest]",
            "iframe[src*=yidun]", "[class*=slider-verify]", "[id*=slider-verify]"
    };

    /**
     * 常见前端框架用这些 class 隐藏节点；命中时该组件不参与判定。
     */
    private static final Set<String> HIDDEN_CLASSES = Set.of(
            "hidden", "hide", "d-none", "is-hidden", "invisible");

    /**
     * 这些标签里的文本不是用户可见正文，不能参与验证文案判定。
     */
    private static final Set<String> NON_TEXT_TAGS = Set.of(
            "script", "style", "noscript", "template");

    private BrowserChallengeDetector() {
    }

    public static boolean isChallenge(Document document) {
        return isChallenge(document, null, null);
    }

    /**
     * 带脚本级忽略策略的判定。
     *
     * ignoreSelectors 命中时直接返回 false：站点把验证码放在登录弹窗里时，
     * 整页仍然是正常内容页。ignoreText 只屏蔽文字型判定，不影响标题和验证容器。
     */
    public static boolean isChallenge(Document document, List<String> ignoreSelectors,
                                      List<String> ignoreText) {
        if (document == null) {
            return false;
        }
        if (matchesIgnoreSelector(document, ignoreSelectors)) {
            return false;
        }
        String location = document.location() == null ? "" : document.location().toLowerCase(Locale.ROOT);
        if (location.contains("/sorry/") || location.contains("enablejs")) {
            return true;
        }
        if (hasStrongChallengeStructure(document)) {
            return true;
        }

        String body = visibleText(document).toLowerCase(Locale.ROOT);
        int visibleLinks = countVisibleLinks(document);
        if (hasSubstantialContent(document, body, visibleLinks)) {
            // 正常内容页不因为标题、正文或登录弹窗里出现验证码而拦截。
            return false;
        }

        String title = document.title() == null ? "" : document.title().toLowerCase(Locale.ROOT);
        String sample = body.length() > 2000 ? body.substring(0, 2000) : body;
        boolean titleSignal = containsAny(title, TITLE_SIGNALS);
        boolean textIgnored = containsAny(sample, ignoreText);
        int textHits = textIgnored ? 0 : countMatches(sample, TEXT_SIGNALS);
        boolean interactiveWidget = hasVisibleInteractiveWidget(document);

        // 小页面里的一段验证文案可以单独成立；否则只算一个证据。
        int textScore = 0;
        if (textHits > 0) {
            boolean tinyPage = body.length() < 200 && visibleLinks == 0;
            textScore = textHits >= 2 || tinyPage ? 2 : 1;
        }
        int score = (titleSignal ? 1 : 0) + textScore + (interactiveWidget ? 1 : 0);
        // 页面还有多条导航链接时，提高判定门槛：避免把“内容页里的登录验证码”
        // 仅凭一个组件和一句说明文字就当成整页验证。
        int required = visibleLinks >= 3 ? 3 : 2;
        return score >= required;
    }

    public static boolean isChallenge(String html) {
        return isChallenge(html, null, null);
    }

    public static boolean isChallenge(String html, List<String> ignoreSelectors,
                                      List<String> ignoreText) {
        if (html == null || html.isBlank()) {
            return false;
        }
        return isChallenge(Jsoup.parse(html), ignoreSelectors, ignoreText);
    }

    private static boolean matchesIgnoreSelector(Document document, List<String> ignoreSelectors) {
        if (ignoreSelectors == null || ignoreSelectors.isEmpty()) {
            return false;
        }
        for (String selector : ignoreSelectors) {
            if (selector == null || selector.isBlank()) {
                continue;
            }
            if (document.selectFirst(selector.trim()) != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasStrongChallengeStructure(Document document) {
        for (String selector : STRONG_PAGE_SELECTORS) {
            for (Element element : document.select(selector)) {
                if (isVisible(element)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasVisibleInteractiveWidget(Document document) {
        for (String selector : INTERACTIVE_SELECTORS) {
            for (Element element : document.select(selector)) {
                if (isVisible(element)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 没有真实排版信息时的可见性判断。
     *
     * 只排除明确的隐藏标记（hidden 属性、aria-hidden、内联 display/visibility、
     * 常见隐藏 class 和未打开的 Bootstrap modal），不对 CSS 文件里的样式做猜测。
     * 这样既不会把隐藏登录弹窗算成验证页，也不会漏掉正常的滑块组件。
     */
    private static boolean isVisible(Element element) {
        if (element == null) {
            return false;
        }
        for (Element current = element; current != null; current = current.parent()) {
            if (current.hasAttr("hidden")) {
                return false;
            }
            if ("true".equalsIgnoreCase(current.attr("aria-hidden"))) {
                return false;
            }
            String style = current.attr("style")
                    .replace(" ", "")
                    .replace("\t", "")
                    .toLowerCase(Locale.ROOT);
            if (style.contains("display:none") || style.contains("visibility:hidden")
                    || style.contains("opacity:0")) {
                return false;
            }
            String classAttr = current.className().toLowerCase(Locale.ROOT);
            if (!classAttr.isBlank()) {
                boolean hiddenClass = false;
                boolean modal = false;
                boolean shown = false;
                for (String token : classAttr.split("\\s+")) {
                    if (HIDDEN_CLASSES.contains(token)) {
                        hiddenClass = true;
                    }
                    if ("modal".equals(token)) {
                        modal = true;
                    }
                    if ("show".equals(token) || "in".equals(token)) {
                        shown = true;
                    }
                }
                if (hiddenClass) {
                    return false;
                }
                // Bootstrap modal 默认隐藏，只有带 show/in 时才真正可见。
                if (modal && !shown) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 页面是否已经有足够的正常内容。
     *
     * 阈值比旧版更宽：只要出现多条链接、较长正文、搜索结果容器，
     * 或文章/视频/表格主体，就认为这是内容页，不按验证页处理。
     */
    private static boolean hasSubstantialContent(Document document, String body, int linkCount) {
        if (looksLikeResults(document)) {
            return true;
        }
        int textLength = body.length();
        if (linkCount > 6 || textLength > 700) {
            return true;
        }
        if (linkCount >= 3 && textLength > 300) {
            return true;
        }
        if (!document.select("article").isEmpty() && textLength > 80) {
            return true;
        }
        if (!document.select("main, [role=main]").isEmpty() && textLength > 250) {
            return true;
        }
        return !document.select("video, table").isEmpty() && textLength > 200;
    }

    /**
     * 只统计可见文本。
     *
     * Jsoup 的 body.text() 会把 display:none 的登录弹窗、模板节点也算进来；
     * 直接用会让“隐藏登录框里的验证码文案”变成误报，因此递归跳过隐藏节点。
     */
    private static String visibleText(Document document) {
        Element body = document.body();
        if (body == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        appendVisibleText(body, text, 4000);
        return text.toString();
    }

    private static void appendVisibleText(Element element, StringBuilder text, int limit) {
        if (element == null || text.length() >= limit || !isVisible(element)
                || NON_TEXT_TAGS.contains(element.tagName())) {
            return;
        }
        String ownText = element.ownText();
        if (!ownText.isBlank()) {
            text.append(ownText).append(' ');
        }
        for (Element child : element.children()) {
            if (text.length() >= limit) {
                return;
            }
            appendVisibleText(child, text, limit);
        }
    }

    private static int countVisibleLinks(Document document) {
        int count = 0;
        for (Element link : document.select("a")) {
            if (isVisible(link)) {
                count++;
            }
        }
        return count;
    }

    private static boolean looksLikeResults(Document document) {
        boolean hasResultContainers = !document.select(
                "#search, #rso, div.MjjYud, div.g, div.tF2Cxc, #b_results, div.result").isEmpty();
        return hasResultContainers && document.select("h3").size() >= 3;
    }

    private static boolean containsAny(String text, List<String> signals) {
        if (signals == null || signals.isEmpty()) {
            return false;
        }
        return signals.stream()
                .filter(signal -> signal != null && !signal.isBlank())
                .map(signal -> signal.toLowerCase(Locale.ROOT))
                .anyMatch(text::contains);
    }

    private static int countMatches(String text, List<String> signals) {
        if (signals == null || signals.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String signal : signals) {
            if (signal != null && !signal.isBlank()
                    && text.contains(signal.toLowerCase(Locale.ROOT))) {
                count++;
            }
        }
        return count;
    }
}
