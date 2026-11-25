package com.elaina.search.service.egress;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import com.elaina.search.config.bangumi.BangumiProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.utils.http.BangumiEndpointResolver;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 出网主机判定测试：脚本声明的通配子域必须能放行到代理，否则分片会落在别的子域上被拦。
 *
 * @author elaina
 */
class EgressHostPolicyTest {

    private ScriptProperties properties;

    private EgressAllowlistService allowlist;

    private ScriptRegistry registry;

    private EgressHostPolicy policy;

    @BeforeEach
    void setUp() {
        properties = new ScriptProperties();
        properties.setAllowedHosts(List.of("safebooru.org"));
        allowlist = mock(EgressAllowlistService.class);
        when(allowlist.isAllowed(anyString())).thenReturn(false);
        registry = mock(ScriptRegistry.class);
        policy = new EgressHostPolicy(properties, allowlist, registry,
                new BangumiEndpointResolver(new BangumiProperties()));
    }

    private void registerScript(List<String> allowedHosts, List<String> imageProxyHosts) {
        ScriptMeta meta = new ScriptMeta();
        meta.setName("demo");
        meta.setAllowedHosts(allowedHosts);
        meta.setImageProxyHosts(imageProxyHosts);
        when(registry.getDefinitions()).thenReturn(List.of(new ScriptDefinition(meta, null, "classpath:scripts/demo.js")));
    }

    @Test
    @DisplayName("配置白名单里的主机直接放行")
    void should_allow_host_from_properties() {
        assertTrue(policy.isAllowed("safebooru.org"));
        assertFalse(policy.isAllowed("unknown.example.com"));
    }

    @Test
    @DisplayName("脚本声明的通配子域放行，通配本身不放行")
    void should_allow_script_wildcard_subdomain() {
        registerScript(List.of("*.girigirilove.com"), List.of());
        assertTrue(policy.isAllowed("ana.girigirilove.com"));
        assertTrue(policy.isAllowed("m3u8.girigirilove.com"));
        assertFalse(policy.isAllowed("girigirilove.com"));
        assertFalse(policy.isAllowed("evil-girigirilove.com"));
    }

    @Test
    @DisplayName("图片代理声明只取等号前的主机")
    void should_allow_image_proxy_host_only() {
        registerScript(List.of(), List.of("i.pixiv.re=https://www.pixiv.net"));
        assertTrue(policy.isAllowed("i.pixiv.re"));
        assertFalse(policy.isAllowed("www.pixiv.net"));
    }

    @Test
    @DisplayName("管理员维护的实时白名单同样生效")
    void should_allow_host_from_admin_allowlist() {
        registerScript(List.of(), List.of());
        when(allowlist.isAllowed("cdn.example.com")).thenReturn(true);
        assertTrue(policy.isAllowed("cdn.example.com"));
    }

    @Test
    @DisplayName("Bangumi 官方与镜像图床放行，方便详情页图片走代理")
    void should_allow_bangumi_image_hosts() {
        registerScript(List.of(), List.of());
        assertTrue(policy.isAllowed("lain.bgm.tv"));

        BangumiProperties bangumiProperties = new BangumiProperties();
        bangumiProperties.setMirror("https://api.bangumi.lat");
        EgressHostPolicy mirrored = new EgressHostPolicy(properties, allowlist, registry,
                new BangumiEndpointResolver(bangumiProperties));

        assertTrue(mirrored.isAllowed("lain.bangumi.lat"));
        assertFalse(mirrored.isAllowed("lain.example.com"));
    }
}
