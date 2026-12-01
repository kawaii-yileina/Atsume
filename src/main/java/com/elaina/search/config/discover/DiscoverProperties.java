package com.elaina.search.config.discover;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 发现页开关（atsume.discover.*）。
 *
 * 刷新周期、抓取页数、排序先验和缓存有效期见 {@link DiscoverLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.discover")
public class DiscoverProperties {

    /**
     * 是否允许后台刷新发现页数据。
     */
    private boolean enabled = true;
}
