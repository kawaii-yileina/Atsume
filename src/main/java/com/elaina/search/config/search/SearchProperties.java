package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 搜索配置（nexus.search.*）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.search")
public class SearchProperties {

    /**
     * 聚合搜索整体超时（毫秒）：单源超时即降级为空结果，不拖垮整次聚合
     */
    private long aggregateTimeoutMillis = 3000;

    /**
     * 聚合时每个网页引擎取的条数
     */
    private int webResultSize = 10;

    /**
     * 聚合时图片源取的条数
     */
    private int picturePageSize = 10;

    /**
     * 是否记录登录用户的搜索历史（需求 R10）
     */
    private boolean historyEnabled = true;

    /**
     * 热词与相关搜索的统计窗口（天）：只统计最近 N 天的搜索记录
     */
    private int hotWindowDays = 30;

    /**
     * 热词与相关搜索的本地缓存时间（分钟）
     */
    private int hotCacheMinutes = 10;

    /**
     * 每个用户最多保留的历史条数（超出后删除最旧记录）
     */
    private int historyMaxPerUser = 100;

    /**
     * 脚本源连续失败达到该次数后暂时跳过（源健康分降级）
     */
    private int failureSkipThreshold = 3;

    /**
     * 被降级脚本的冷却时间（分钟）：冷却结束后允许重试，成功即恢复
     */
    private int failureSkipCooldownMinutes = 10;
}
