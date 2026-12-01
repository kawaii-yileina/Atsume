package com.elaina.search.job.once;

import java.time.LocalDateTime;

import com.elaina.search.config.ai.LlmTraceLimits;
import com.elaina.search.config.ai.LlmTraceProperties;
import com.elaina.search.service.ai.LlmCallLogService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 模型调用日志启动清理：按保留天数删除过期记录，控制 SQLite 体积。
 *
 * 清理失败只记录日志，不阻断应用启动；下一次启动会再次尝试。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmCallLogCleaner implements ApplicationRunner {

    private final LlmCallLogService llmCallLogService;

    private final LlmTraceProperties properties;

    @Override
    public void run(ApplicationArguments args) {
        int retentionDays = LlmTraceLimits.RETENTION_DAYS;
        if (retentionDays <= 0) {
            return;
        }
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        try {
            int removed = llmCallLogService.deleteBefore(cutoff);
            if (removed > 0) {
                log.info("cleaned {} llm call logs before {}", removed, cutoff);
            }
        } catch (Exception e) {
            log.warn("clean llm call logs failed, cutoff={}, reason={}", cutoff, e.getMessage());
        }
    }
}
