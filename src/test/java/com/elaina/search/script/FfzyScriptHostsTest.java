package com.elaina.search.script;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.utils.http.NetUtils;
import com.elaina.search.utils.http.SafeHttpClientFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 非凡资源播放域名回归。
 *
 * 资源站会不定期更换 CDN 域名；脚本白名单漏掉一个域名，详情能打开但选集探测
 * 会直接报“地址不在脚本白名单内”，用户看到的就是拿不到视频。这里把已知播放
 * 域名固化下来，新增域名时测试会提醒同时更新白名单和直连列表。
 *
 * @author elaina
 */
class FfzyScriptHostsTest {

    /**
     * 2026-11 从非凡资源详情接口抽样得到的播放主机。
     */
    private static final List<String> PLAYBACK_HOSTS = List.of(
            "super.ffzy-online6.com",
            "svip.feifei-play.com",
            "vip.ffzy-plays.com",
            "vod.feifei-kan.com",
            "vip.ffzy-play9.com",
            "vod.ffzy-bofang.com",
            "vip.ffzy-play5.com",
            "vip.ffzy-online3.com",
            "vod.ffzy-plays50.com",
            "vip.ffzy-online5.com",
            "vip.ffzy-online1.com",
            "vip.ffzy-play2.com",
            "vip.ffzy-play6.com",
            "vip.ffzyread2.com");

    @Test
    @DisplayName("非凡脚本白名单覆盖当前所有播放 CDN")
    void should_allow_all_current_playback_hosts() throws Exception {
        String source = new ClassPathResource("scripts/ffzy.js")
                .getContentAsString(StandardCharsets.UTF_8);
        ScriptMeta meta = ScriptMetaParser.parse(source);
        assertTrue(meta != null, "ffzy.js 缺少元数据头");
        for (String host : PLAYBACK_HOSTS) {
            assertTrue(NetUtils.hostAllowed(host, meta.getAllowedHosts()),
                    "ffzy.js allowedHosts 缺少播放域名: " + host);
        }
    }

    @Test
    @DisplayName("非凡播放 CDN 默认绕过出站代理")
    void should_bypass_proxy_for_all_current_playback_hosts() {
        ScriptProperties properties = new ScriptProperties();
        for (String host : PLAYBACK_HOSTS) {
            assertTrue(SafeHttpClientFactory.hostBypassed(host, properties.getProxyBypassHosts()),
                    "atsume.script.proxy-bypass-hosts 缺少播放域名: " + host);
        }
    }
}
