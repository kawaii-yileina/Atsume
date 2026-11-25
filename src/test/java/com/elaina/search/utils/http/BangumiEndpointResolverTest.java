package com.elaina.search.utils.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elaina.search.config.bangumi.BangumiProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bangumi 镜像地址解析：域名替换、封面替换和非法配置回退。
 *
 * @author elaina
 */
class BangumiEndpointResolverTest {

    private BangumiEndpointResolver resolver(String mirror) {
        BangumiProperties properties = new BangumiProperties();
        properties.setMirror(mirror);
        return new BangumiEndpointResolver(properties);
    }

    @Test
    @DisplayName("未配置镜像时使用官方域名，封面原样返回")
    void should_use_official_endpoints_by_default() {
        BangumiEndpointResolver resolver = resolver("");

        assertFalse(resolver.mirrorEnabled());
        assertEquals("https://api.bgm.tv/v0/subjects/1",
                resolver.api("/v0/subjects/1"));
        assertEquals("https://next.bgm.tv/p1/calendar",
                resolver.next("/p1/calendar"));
        assertEquals("https://lain.bgm.tv/pic/cover/l/a.jpg",
                resolver.resolveCover("https://lain.bgm.tv/pic/cover/l/a.jpg"));
    }

    @Test
    @DisplayName("配置镜像后目录、搜索和封面都换到镜像域名")
    void should_rewrite_api_and_cover_to_mirror() {
        BangumiEndpointResolver resolver = resolver("https://api.bangumi.lat/");

        assertTrue(resolver.mirrorEnabled());
        assertEquals("https://api.bangumi.lat/v0/search/subjects",
                resolver.api("/v0/search/subjects"));
        assertEquals("https://api.bangumi.lat/p1/calendar",
                resolver.next("/p1/calendar"));
        assertEquals("https://lain.bangumi.lat/pic/cover/l/a.jpg?x=1",
                resolver.resolveCover("https://lain.bgm.tv/pic/cover/l/a.jpg?x=1"));
        // 非 Bangumi 图床不动，避免影响资源站封面
        assertEquals("https://pic.feifeixiang.com/a.jpg",
                resolver.resolveCover("https://pic.feifeixiang.com/a.jpg"));
    }

    @Test
    @DisplayName("自建反代没有 api 前缀时，封面沿用镜像域名")
    void should_keep_mirror_host_for_custom_proxy() {
        BangumiEndpointResolver resolver = resolver("https://bgm-proxy.example.com");

        assertEquals("https://bgm-proxy.example.com/pic/cover/l/a.jpg",
                resolver.resolveCover("https://lain.bgm.tv/pic/cover/l/a.jpg"));
    }

    @Test
    @DisplayName("镜像地址非法时回退官方，避免整个发现页不可用")
    void should_ignore_invalid_mirror() {
        for (String mirror : new String[]{"api.bangumi.lat", "ftp://x.example.com", "   "}) {
            BangumiEndpointResolver resolver = resolver(mirror);
            assertFalse(resolver.mirrorEnabled(), mirror);
            assertEquals("https://api.bgm.tv/v0/subjects/1",
                    resolver.api("/v0/subjects/1"), mirror);
        }
    }

    @Test
    @DisplayName("图片代理只放行 Bangumi 官方与当前镜像图床")
    void should_recognize_bangumi_image_hosts() {
        BangumiEndpointResolver official = resolver("");
        assertTrue(official.isImageHost("lain.bgm.tv"));
        assertFalse(official.isImageHost("lain.bangumi.lat"));
        assertFalse(official.isImageHost(""));

        BangumiEndpointResolver mirrored = resolver("https://api.bangumi.lat");
        assertTrue(mirrored.isImageHost("lain.bgm.tv"));
        assertTrue(mirrored.isImageHost("lain.bangumi.lat"));
        assertFalse(mirrored.isImageHost("lain.example.com"));
    }
}
