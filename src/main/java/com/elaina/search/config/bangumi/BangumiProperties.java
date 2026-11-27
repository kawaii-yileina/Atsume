package com.elaina.search.config.bangumi;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * Bangumi 访问配置。
 *
 * 官方接口在部分网络下会被污染或阻断，允许用户填写一个镜像地址；
 * 留空时全部请求走官方域名。镜像只影响请求地址，不改变解析逻辑。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.bangumi")
public class BangumiProperties {

    /**
     * API 镜像地址，例如 `https://api.bangumi.lat`。
     *
     * 留空表示使用官方 `api.bgm.tv` 与 `next.bgm.tv`。填写后目录、搜索、
     * 详情和评论都走同一个镜像；封面会尝试换成对应的 `lain.` 域名。
     */
    private String mirror = "";
}
