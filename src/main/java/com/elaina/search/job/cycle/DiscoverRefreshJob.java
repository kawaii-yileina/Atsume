package com.elaina.search.job.cycle;

import com.elaina.search.config.discover.DiscoverLimits;
import com.elaina.search.service.discover.DiscoverService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 发现页后台刷新：每小时醒一次，只在缓存过期时真正请求外部接口。
 *
 * 用固定间隔而不是固定时刻，是因为桌面应用不保证凌晨开着；
 * 每次启动一段时间后自然会补上这一天的数据。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class DiscoverRefreshJob {

    private final DiscoverService discoverService;

    @Scheduled(fixedDelay = DiscoverLimits.REFRESH_INTERVAL_MILLIS, initialDelay = 90_000L)
    public void run() {
        try {
            discoverService.refreshIfExpired();
        } catch (Exception e) {
            log.error("discover refresh job error", e);
        }
    }
}
