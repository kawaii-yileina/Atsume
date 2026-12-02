package com.elaina.search.config.app;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 订阅更新流开关（atsume.subscription.*）。
 *
 * 轮询频率、数量上限和快照规模见 {@link SubscriptionLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.subscription")
public class SubscriptionProperties {

    /**
     * 订阅更新流总开关。
     */
    private boolean enabled = true;
}
