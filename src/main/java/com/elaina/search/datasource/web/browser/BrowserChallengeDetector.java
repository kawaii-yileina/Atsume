package com.elaina.search.datasource.web.browser;

import java.util.List;
import java.util.Locale;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * 识别人类验证、人机校验和异常流量拦截页。
 *
 * @author elaina
 */
public final class BrowserChallengeDetector {

    private static final List<String> TITLE_SIGNALS = List.of(
            "captcha", "verify you are human", "unusual traffic", "robot check",
            "challenge platform", "请输入验证码", "安全验证", "人机验证", "滑动验证",
            "访问验证", "异常流量");

    private static final List<String> TEXT_SIGNALS = List.of(
            "verify you are human", "unusual traffic", "robot check",
            "challenge platform", "请输入验证码", "安全验证", "人机验证", "滑动验证",
            "访问验证", "异常流量", "流量异常", "系统检测到异常");

    private static final String[] CHALLENGE_SELECTORS = {
            "form[action*=sorry]", "#captcha-form", ".g-recaptcha",
            "iframe[src*=recaptcha]", "iframe[src*=captcha]", "input[name*=captcha]",
            "input[id*=captcha]", "img[src*=captcha]", "div[id*=captcha]"
    };

    private BrowserChallengeDetector() {
    }

    public static boolean isChallenge(Document document) {
        if (document == null) {
            return false;
        }
        String title = document.title() == null ? "" : document.title().toLowerCase(Locale.ROOT);
        if (containsAny(title, TITLE_SIGNALS)) {
            return true;
        }
        String location = document.location() == null ? "" : document.location().toLowerCase(Locale.ROOT);
        if (location.contains("/sorry/") || location.contains("enablejs")) {
            return true;
        }
        for (String selector : CHALLENGE_SELECTORS) {
            if (document.selectFirst(selector) != null) {
                return true;
            }
        }
        String body = document.body() == null ? "" : document.body().text().toLowerCase(Locale.ROOT);
        String sample = body.length() > 2000 ? body.substring(0, 2000) : body;
        return !looksLikeResults(document) && containsAny(sample, TEXT_SIGNALS);
    }

    public static boolean isChallenge(String html) {
        if (html == null || html.isBlank()) {
            return false;
        }
        return isChallenge(Jsoup.parse(html));
    }

    private static boolean looksLikeResults(Document document) {
        boolean hasResultContainers = !document.select(
                "#search, #rso, div.MjjYud, div.g, div.tF2Cxc, #b_results, div.result").isEmpty();
        return hasResultContainers && document.select("h3").size() >= 3;
    }

    private static boolean containsAny(String text, List<String> signals) {
        return signals.stream().anyMatch(text::contains);
    }
}
