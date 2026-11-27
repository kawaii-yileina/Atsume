package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 搜索质量配置（atsume.search.quality.*，A4.2 搜索质量基建）
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.search.quality")
public class QualityProperties {

    private DeadLink deadLink = new DeadLink();

    /**
     * 死链探测配置
     */
    @Data
    public static class DeadLink {

        /**
         * 是否启用死链过滤
         */
        private boolean enabled = true;

        /**
         * 单条探测超时（毫秒）：超时视为"未确认失效"，保留结果
         */
        private long timeoutMillis = 300;

        /**
         * 单页探测总预算（毫秒）：超过预算不再等待，未完成的按"未失效"处理
         */
        private long budgetMillis = 500;

        /**
         * 探测结果缓存时间（分钟）
         */
        private int cacheMinutes = 30;
    }
}
