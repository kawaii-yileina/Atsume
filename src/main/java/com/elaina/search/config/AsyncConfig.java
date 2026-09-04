package com.elaina.search.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 并发配置：查询与爬虫双线程池隔离（编码要求 §3 高并发）
 * <p>隔离目的：爬虫是慢 IO，若与 ES/DB 查询共用线程池，爬虫抖动会拖垮全部搜索。</p>
 *
 * @author elaina
 */
@Configuration
public class AsyncConfig {

    /**
     * ES/DB 查询线程池（CPU 密集偏轻 IO，池体较小）
     */
    @Bean(name = "searchQueryExecutor")
    public ThreadPoolTaskExecutor searchQueryExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("search-query-");
        executor.setCorePoolSize(8);
        executor.setMaxPoolSize(16);
        // 有界队列防止内存溢出
        executor.setQueueCapacity(200);
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        // 优雅关闭：等待在途任务完成，避免停机丢请求
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

    /**
     * 爬虫 IO 线程池（慢 IO，池体更大、超时熔断由调用方 orTimeout 保证）
     */
    @Bean(name = "crawlExecutor")
    public ThreadPoolTaskExecutor crawlExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("crawl-");
        executor.setCorePoolSize(16);
        executor.setMaxPoolSize(32);
        executor.setQueueCapacity(200);
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }
}
