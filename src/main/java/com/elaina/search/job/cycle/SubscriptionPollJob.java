package com.elaina.search.job.cycle;

import com.elaina.search.config.app.SubscriptionProperties;
import com.elaina.search.service.personal.SubscriptionService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 订阅巡检任务：每 scan-interval-minutes 醒一次，
 * 只处理"距上次检查超过 poll-interval-minutes（3 小时）"的订阅（单订阅节奏与任务解耦）
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SubscriptionPollJob {

    private final SubscriptionService subscriptionService;

    private final SubscriptionProperties subscriptionProperties;

    @Scheduled(fixedDelay = 600_000L, initialDelay = 120_000L)
    public void run() {
        if (!subscriptionProperties.isEnabled()) {
            return;
        }
        try {
            subscriptionService.pollDueSubscriptions();
        } catch (Exception e) {
            log.error("subscription poll job error", e);
        }
    }
}
