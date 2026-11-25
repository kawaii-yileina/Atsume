package com.elaina.search.datasource.web.engine;

import com.elaina.search.model.captcha.CaptchaChallengeCollector;

/**
 * Web 搜索引擎抓取请求，携带本机 Cookie、UA 和验证码收集器。
 *
 * @param cookieHeader 人工验证成功后的 Cookie，可为空
 * @param userAgent    与 Cookie 绑定的 UA，可为空
 * @param challenges   验证码挑战收集器，可为 null
 * @author elaina
 */
public record WebEngineRequest(String cookieHeader, String userAgent,
                               CaptchaChallengeCollector challenges) {

    public static WebEngineRequest empty() {
        return new WebEngineRequest("", "", null);
    }

    public boolean hasSession() {
        return cookieHeader != null && !cookieHeader.isBlank();
    }

    public boolean canPromptCaptcha() {
        return challenges != null;
    }

    public String cacheSuffix() {
        if (!hasSession()) {
            return ":anon";
        }
        return ":c" + cookieHeader.hashCode();
    }
}
