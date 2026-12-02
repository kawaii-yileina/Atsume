package com.elaina.search.service.egress;

import java.util.List;
import java.util.Locale;

import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.http.NetUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 出网主机判定：图片代理和视频代理共用同一套白名单规则。
 *
 * 允许范围包括配置文件白名单、页面维护的实时白名单，以及任一已装脚本声明的站点；
 * 这样脚本能访问的媒体主机，代理也能访问，不会出现“脚本能抓、播放器拉不到”的割裂。
 *
 * 脚本声明里常用 {@code *.example.com} 表示整站子域（例如分片会落在 cdn.example.com），
 * 因此这里统一走 {@link NetUtils#hostAllowed} 的通配匹配，而不是逐字比较主机名。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class EgressHostPolicy {

    private final ScriptProperties properties;

    private final EgressAllowlistService egressAllowlist;

    private final ScriptRegistry scriptRegistry;

    private final BangumiEndpointResolver bangumiEndpointResolver;

    public boolean isAllowed(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (globallyAllowed(normalized)) {
            return true;
        }
        if (scriptRegistry == null) {
            return false;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (definition.meta() != null && scriptAllows(definition.meta(), normalized)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 带来源脚本的判定：来源可识别时只按该脚本声明的白名单放行，
     * 避免代理成为“所有已装脚本主机”的并集。
     *
     * 来源缺失或识别不了（例如 Bangumi 封面、历史数据里的播放地址）时回退到并集，
     * 否则升级后老地址会直接失效；调用方应尽量把脚本名带进代理请求。
     *
     * @param sourceName 脚本名或展示名，可为空
     */
    public boolean isAllowed(String host, String sourceName) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (globallyAllowed(normalized)) {
            return true;
        }
        ScriptDefinition definition = resolveDefinition(sourceName);
        if (definition == null || definition.meta() == null) {
            return isAllowed(normalized);
        }
        return scriptAllows(definition.meta(), normalized);
    }

    /**
     * 配置白名单、实时白名单、Bangumi 图床以及凭据图片主机。
     * 这些主机不属于某一个脚本，任何来源都可以访问。
     */
    private boolean globallyAllowed(String host) {
        if (NetUtils.hostAllowed(host, properties.getAllowedHosts())) {
            return true;
        }
        // Bangumi 图床不在脚本站点的默认白名单里；图片代理要能处理封面、头像和角色图。
        if (bangumiEndpointResolver != null && bangumiEndpointResolver.isImageHost(host)) {
            return true;
        }
        if (egressAllowlist != null && egressAllowlist.isAllowed(host)) {
            return true;
        }
        return ScriptLimits.CREDENTIAL_IMAGE_HOSTS.containsKey(host);
    }

    private boolean scriptAllows(ScriptMeta meta, String host) {
        return NetUtils.hostAllowed(host, meta.getAllowedHosts())
                || matchesImageProxyHost(host, meta.getImageProxyHosts());
    }

    /**
     * 先按脚本名精确匹配，再按展示名匹配；前端拿到的是展示名。
     */
    private ScriptDefinition resolveDefinition(String sourceName) {
        if (scriptRegistry == null || sourceName == null || sourceName.isBlank()) {
            return null;
        }
        String trimmed = sourceName.trim();
        ScriptDefinition byName = scriptRegistry.getDefinition(trimmed);
        if (byName != null) {
            return byName;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            ScriptMeta meta = definition.meta();
            if (meta != null && trimmed.equals(meta.getDisplayName())) {
                return definition;
            }
        }
        return null;
    }

    /**
     * 图片代理声明可能写成 host=siteBase 的形式，只取等号前的主机用于放行判断。
     */
    private boolean matchesImageProxyHost(String host, List<String> entries) {
        if (entries == null || entries.isEmpty()) {
            return false;
        }
        for (String entry : entries) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            String candidate = entry.split("=", 2)[0].trim();
            if (NetUtils.hostAllowed(host, List.of(candidate))) {
                return true;
            }
        }
        return false;
    }
}
