package com.elaina.search.utils.http;

import java.net.URI;
import java.util.Locale;

import com.elaina.search.config.bangumi.BangumiProperties;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Bangumi 请求地址解析：官方域名与可配置镜像之间切换。
 *
 * 只替换域名，路径和查询串保持不变，这样各业务代码仍然按官方接口写，
 * 镜像失效时把配置清空即可回到官方，不需要改代码。
 *
 * 镜像地址必须是完整的 http(s) 地址；填错时按官方处理，避免整个发现页不可用。
 *
 * @author elaina
 */
@Component
@Slf4j
public class BangumiEndpointResolver {

    private static final String OFFICIAL_API = "https://api.bgm.tv";

    private static final String OFFICIAL_NEXT = "https://next.bgm.tv";

    private static final String OFFICIAL_IMAGE_HOST = "lain.bgm.tv";

    private static final String INVALID_MIRROR_WARNING =
            "bangumi mirror ignored, invalid url: {}";

    private final String mirror;

    public BangumiEndpointResolver(BangumiProperties properties) {
        this.mirror = normalize(properties.getMirror());
    }

    /**
     * 官方 API 路径，例如 `/v0/subjects/1`。
     */
    public String api(String path) {
        return base() + path;
    }

    /**
     * next.bgm.tv 路径，例如 `/p1/calendar`。
     *
     * 镜像约定同时反代 api 与 next，因此这里和 api 使用同一个域名。
     */
    public String next(String path) {
        return (mirror.isEmpty() ? OFFICIAL_NEXT : mirror) + path;
    }

    public boolean mirrorEnabled() {
        return !mirror.isEmpty();
    }

    /**
     * 判断一个主机是否是 Bangumi 图床（官方或当前镜像）。
     *
     * 图片代理需要放行这两个主机，否则详情页封面、头像和角色图会被白名单拦掉。
     */
    public boolean isImageHost(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (OFFICIAL_IMAGE_HOST.equals(normalized)) {
            return true;
        }
        if (mirror.isEmpty()) {
            return false;
        }
        try {
            String mirrorHost = URI.create(mirror).getHost();
            if (mirrorHost == null || mirrorHost.isBlank()) {
                return false;
            }
            String imageHost = mirrorHost.startsWith("api.")
                    ? "lain." + mirrorHost.substring("api.".length())
                    : mirrorHost;
            return imageHost.equalsIgnoreCase(normalized);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 把封面地址换到镜像图床。
     *
     * 只处理 `lain.bgm.tv`，其它站点（资源站、图库）原样返回。镜像域名是
     * `api.` 开头时按社区约定换成 `lain.`，自建反代没有这个前缀时沿用原域名。
     */
    public String resolveCover(String url) {
        if (mirror.isEmpty() || url == null || url.isBlank()) {
            return url;
        }
        try {
            URI source = URI.create(url);
            if (!"https".equalsIgnoreCase(source.getScheme())
                    && !"http".equalsIgnoreCase(source.getScheme())) {
                return url;
            }
            String host = source.getHost() == null
                    ? "" : source.getHost().toLowerCase(Locale.ROOT);
            if (!OFFICIAL_IMAGE_HOST.equals(host)) {
                return url;
            }
            URI mirrorUri = URI.create(mirror);
            String mirrorHost = mirrorUri.getHost();
            if (mirrorHost == null || mirrorHost.isBlank()) {
                return url;
            }
            String imageHost = mirrorHost.startsWith("api.")
                    ? "lain." + mirrorHost.substring("api.".length())
                    : mirrorHost;
            return new URI(mirrorUri.getScheme(), null, imageHost,
                    mirrorUri.getPort(), source.getPath(), source.getQuery(), null).toString();
        } catch (Exception e) {
            return url;
        }
    }

    private String base() {
        return mirror.isEmpty() ? OFFICIAL_API : mirror;
    }

    private String normalize(String value) {
        String text = value == null ? "" : value.trim();
        if (text.isEmpty()) {
            return "";
        }
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        try {
            URI uri = URI.create(text);
            String scheme = uri.getScheme() == null
                    ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((!scheme.equals("http") && !scheme.equals("https"))
                    || uri.getHost() == null || uri.getHost().isBlank()) {
                log.warn(INVALID_MIRROR_WARNING, value);
                return "";
            }
            return text;
        } catch (IllegalArgumentException e) {
            log.warn(INVALID_MIRROR_WARNING, value);
            return "";
        }
    }
}
