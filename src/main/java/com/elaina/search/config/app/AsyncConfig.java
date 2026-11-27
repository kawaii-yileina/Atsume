package com.elaina.search.config.app;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 并发配置：查询与爬虫双线程池隔离（编码要求 §3 高并发）
 * 隔离目的：爬虫是慢 IO，若与 ES/DB 查询共用线程池，爬虫抖动会拖垮全部搜索。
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
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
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
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

    /**
     * 脚本开发流水线线程池（A4.1 §9.13：AI 开发任务低并发，避免成本与源站压力失控）
 * core 2 / max 4 / queue 20 / CallerRuns：队列满时由提交线程兜底执行，不丢任务。
     */
    @Bean(name = "scriptDevExecutor")
    public ThreadPoolTaskExecutor scriptDevExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("script-dev-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

    /**
     * 源探测 SSE 专用线程池：每个请求会占用一个线程直到探测结束，
     * 不能用公共池，也不能无限排队。超出容量直接拒绝，由控制器返回 429。
     */
    @Bean(name = "sourceStreamExecutor")
    public ThreadPoolTaskExecutor sourceStreamExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("source-stream-");
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(8);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        return executor;
    }
}
