package com.elaina.search.datasource.web.engine;

import com.elaina.search.model.captcha.CaptchaChallengeCollector;

/**
 * Web 搜索引擎抓取请求，携带当前用户 Cookie、UA 和验证码收集器。
 *
 * @param userId       当前用户 id，匿名时为 null
 * @param cookieHeader 人工验证成功后的 Cookie，可为空
 * @param userAgent    与 Cookie 绑定的 UA，可为空
 * @param challenges   验证码挑战收集器，可为 null
 * @author elaina
 */
public record WebEngineRequest(Long userId, String cookieHeader, String userAgent,
                               CaptchaChallengeCollector challenges) {

    public static WebEngineRequest anonymous() {
        return new WebEngineRequest(null, "", "", null);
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
        return ":u" + userId + ":c" + cookieHeader.hashCode();
    }
}
