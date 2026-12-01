package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.AnimeLimits;

import lombok.Data;

/**
 * 番剧用户开关与第三方密钥（atsume.search.anime.*）。
 *
 * 请求超时、条数上限和数据源地址见 {@link AnimeLimits}。
 * 弹弹play 的 AppId/AppKey 由启动环境注入，源码不保存密钥值。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search.anime")
public class AnimeProperties {

    /**
     * 是否请求 Bangumi 元数据。
     */
    private boolean metadataEnabled = true;

    /**
     * 是否启用 DandanPlay 弹幕。未配置 AppId/AppKey 时自动降级为空弹幕。
     */
    private boolean danmakuEnabled = true;

    /**
     * 弹弹play AppId，通过 DANDANPLAY_APP_ID 环境变量注入。
     */
    private String dandanAppId = "";

    /**
     * 弹弹play AppKey，通过 DANDANPLAY_APP_SECRET 环境变量注入。
     */
    private String dandanAppKey = "";

    /**
     * B 站公开弹幕。读取不需要登录，也不做发送。
     */
    private boolean bilibiliDanmakuEnabled = true;
}
