package com.elaina.search.datasource.web.engine;

import java.util.function.Function;

import com.elaina.search.model.captcha.CaptchaChallengeCollector;

/**
 * 一次网页搜索请求携带的用户会话信息。
 *
 * Cookie 按目标主机求值：搜索引擎可能跟随跳转，整段 Cookie 会在跳到第三方站点时
 * 一起发出去。验证 Cookie 只属于验证时的主机，这里用 {@code cookieForHost}
 * 在每一跳按主机取。
 *
 * @param cookieForHost 按主机返回可用的 Cookie 头，可为空
 * @param userAgent     验证时使用的浏览器 UA，可为空
 * @param challenges    验证码收集器，可为空
 * @param sessionSuffix 缓存隔离后缀，匿名状态固定为 {@code :anon}
 * @author elaina
 */
public record WebEngineRequest(Function<String, String> cookieForHost,
                               String userAgent,
                               CaptchaChallengeCollector challenges,
                               String sessionSuffix) {

    public static WebEngineRequest empty() {
        return new WebEngineRequest(host -> "", "", null, ":anon");
    }

    /**
     * 取当前目标主机可用的 Cookie；没有会话时返回空串。
     */
    public String cookieHeader(String host) {
        return cookieForHost == null ? "" : cookieForHost.apply(host);
    }

    public boolean hasSession() {
        return sessionSuffix != null && !":anon".equals(sessionSuffix);
    }

    public boolean canPromptCaptcha() {
        return challenges != null;
    }

    /**
     * 缓存键后缀：匿名会话与携带验证 Cookie 的会话不能互相命中。
     */
    public String cacheSuffix() {
        return hasSession() ? sessionSuffix : ":anon";
    }
}
