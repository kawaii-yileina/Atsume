package com.elaina.search.config.search;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 番剧元数据与弹幕配置。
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

    private String dandanAppId = "";

    private String dandanAppKey = "";

    private long metadataTimeoutMillis = 6000;

    private long danmakuTimeoutMillis = 6000;

    /**
     * 吐槽每页条数。Bangumi 单页上限 50，再多也没有意义。
     */
    private int commentPageSize = 20;

    /**
     * 吐槽单次请求的硬上限，防止前端传入过大的 limit。
     */
    private int commentMaxLimit = 50;

    /**
     * B 站公开弹幕。读取不需要登录，也不做发送。
     */
    private boolean bilibiliDanmakuEnabled = true;

    /**
     * bangumi-data 的年份/月份分片地址，按顺序尝试。
     *
     * 这个数据集把 Bangumi 条目和 B 站 season_id 对起来，避免调用会被风控的
     * B 站搜索接口。优先用 jsDelivr，失败再回源 GitHub。
     */
    private List<String> bangumiDataBaseUrls = List.of(
            "https://fastly.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://gcore.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://cdn.jsdelivr.net/gh/bangumi-data/bangumi-data@master/data/items",
            "https://raw.githubusercontent.com/bangumi-data/bangumi-data/master/data/items");

    /** 单集弹幕条数上限，防止热门集把内存和渲染压垮 */
    private int bilibiliCommentLimit = 8_000;
}

