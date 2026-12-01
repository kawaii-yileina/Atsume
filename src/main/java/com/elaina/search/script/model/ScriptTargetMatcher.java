package com.elaina.search.script.model;

import java.net.URI;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

/**
 * 按目标站点匹配脚本：内置源没有 sourceUrl，只能用 allowedHosts 保守判断。
 *
 * 抽成独立工具，避免 AI 工具与修复流水线各写一套规则后互相漂移。
 *
 * @author elaina
 */
public final class ScriptTargetMatcher {

    private ScriptTargetMatcher() {
    }

    /**
     * 在给定脚本定义中找最可能对应的脚本名；找不到返回空串。
     */
    public static String findScriptName(List<ScriptDefinition> definitions, String targetUrl) {
        String host = hostOf(targetUrl);
        if (StringUtils.isBlank(host) || definitions == null) {
            return "";
        }
        for (ScriptDefinition definition : definitions) {
            List<String> allowedHosts = definition.meta().getAllowedHosts();
            if (allowedHosts == null) {
                continue;
            }
            if (allowedHosts.stream().anyMatch(allowed -> hostMatches(allowed, host))) {
                return definition.meta().getName();
            }
        }
        return "";
    }

    public static String hostOf(String url) {
        if (StringUtils.isBlank(url)) {
            return "";
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? "" : host.toLowerCase();
        } catch (RuntimeException e) {
            return "";
        }
    }

    public static boolean hostMatches(String allowed, String host) {
        if (StringUtils.isBlank(allowed) || StringUtils.isBlank(host)) {
            return false;
        }
        String normalized = allowed.trim().toLowerCase();
        if (normalized.startsWith("*.")) {
            normalized = normalized.substring(2);
        }
        return host.equals(normalized)
                || host.endsWith("." + normalized)
                || stripWww(host).equals(stripWww(normalized));
    }

    private static String stripWww(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }
}
