package com.elaina.search.config.search;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.elaina.search.config.search.limits.QualityLimits;

import lombok.Data;

/**
 * 搜索质量开关（atsume.search.quality.*）。
 *
 * 探测超时与预算见 {@link QualityLimits}。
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
    }
}
