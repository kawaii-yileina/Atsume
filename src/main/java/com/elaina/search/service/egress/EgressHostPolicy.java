package com.elaina.search.service.egress;

import java.util.List;
import java.util.Locale;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.http.NetUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 出网主机判定：图片代理和视频代理共用同一套白名单规则。
 *
 * 允许范围包括配置文件白名单、管理员在页面维护的实时白名单，以及任一已装脚本声明的站点；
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
        if (NetUtils.hostAllowed(normalized, properties.getAllowedHosts())) {
            return true;
        }
        // Bangumi 图床不在脚本站点的默认白名单里；图片代理要能处理封面、头像和角色图。
        if (bangumiEndpointResolver != null && bangumiEndpointResolver.isImageHost(normalized)) {
            return true;
        }
        if (egressAllowlist != null && egressAllowlist.isAllowed(normalized)) {
            return true;
        }
        if (scriptRegistry == null) {
            return false;
        }
        for (ScriptDefinition definition : scriptRegistry.getDefinitions()) {
            if (definition.meta() == null) {
                continue;
            }
            if (NetUtils.hostAllowed(normalized, definition.meta().getAllowedHosts())) {
                return true;
            }
            if (matchesImageProxyHost(normalized, definition.meta().getImageProxyHosts())) {
                return true;
            }
        }
        return false;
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
