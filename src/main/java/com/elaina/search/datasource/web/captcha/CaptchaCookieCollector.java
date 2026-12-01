package com.elaina.search.datasource.web.captcha;

import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;

import org.apache.commons.lang3.StringUtils;

/**
 * 从浏览器 Cookie 列表中筛出与目标站点相关的部分，拼成 HTTP Cookie 请求头。
 *
 * 浏览器 profile 里可能同时存在多个站点的 Cookie，直接整体保存会把无关会话写进脚本存储，
 * 因此按域名后缀匹配：目标主机本身、父域（如 www.pixiv.net 对应 .pixiv.net）都算命中。
 *
 * @author elaina
 */
public final class CaptchaCookieCollector {

    private CaptchaCookieCollector() {
    }

    /**
     * @param cookies CDP Network.getCookies 返回的 cookies 数组
     * @param host    目标站点主机（小写）
     * @return name=value; name=value 形式，未命中返回空串
     */
    public static String toCookieHeader(JsonNode cookies, String host) {
        if (cookies == null || !cookies.isArray() || StringUtils.isBlank(host)) {
            return "";
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        StringBuilder header = new StringBuilder();
        for (JsonNode cookie : cookies) {
            String name = cookie.path("name").asText("");
            String value = cookie.path("value").asText("");
            String domain = cookie.path("domain").asText("");
            if (StringUtils.isBlank(name) || StringUtils.isBlank(domain) || !matches(normalizedHost, domain)) {
                continue;
            }
            if (!header.isEmpty()) {
                header.append("; ");
            }
            header.append(name).append('=').append(value);
        }
        return header.toString();
    }

    private static boolean matches(String host, String domain) {
        String normalizedDomain = domain.toLowerCase(Locale.ROOT);
        if (normalizedDomain.startsWith(".")) {
            normalizedDomain = normalizedDomain.substring(1);
        }
        if (normalizedDomain.isEmpty()) {
            return false;
        }
        return host.equals(normalizedDomain) || host.endsWith("." + normalizedDomain);
    }
}
