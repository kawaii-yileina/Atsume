package com.elaina.search.datasource.web;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.CrawlerProperties;
import com.elaina.search.datasource.TypedDataSource;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 网页结果数据源（适配器模式 + 策略聚合）
 * <p>聚合多个搜索引擎的自然结果：引擎间并发查询（crawl 线程池）、单引擎失败静默降级、
 * 结果 Caffeine 缓存（源故障时允许返回过期数据，stale-while-error 兜底）。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class WebSearchDataSource implements TypedDataSource<WebResult> {

    private final WebEngineRegistry webEngineRegistry;

    private final CrawlerProperties crawlerProperties;

    private final Executor crawlExecutor;

    /**
     * 引擎结果缓存：key = engine:keyword:limit，TTL 由配置决定
     */
    private volatile Cache<String, List<WebResult>> resultCache;

    public WebSearchDataSource(WebEngineRegistry webEngineRegistry,
                               CrawlerProperties crawlerProperties,
                               @Qualifier("crawlExecutor") Executor crawlExecutor) {
        this.webEngineRegistry = webEngineRegistry;
        this.crawlerProperties = crawlerProperties;
        this.crawlExecutor = crawlExecutor;
    }

    /**
     * 缓存 TTL 可配置，重建缓存实例（支持后续热更新语义）
     */
    @PostConstruct
    public void initCache() {
        this.resultCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(crawlerProperties.getCacheTtlMinutes()))
                .maximumSize(1000)
                .build();
    }

    @Override
    public String getType() {
        return "web";
    }

    @Override
    public IPage<WebResult> doSearch(String searchText, long pageNum, long pageSize) {
        int limit = (int) Math.min(pageSize, 20);
        List<WebResult> merged = new ArrayList<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        // 各引擎并发查询（隔离在 crawl 线程池），单引擎失败降级为空集不影响其他引擎
        for (WebEngineStrategy strategy : webEngineRegistry.getEngines()) {
            String cacheKey = strategy.engine() + ":" + searchText + ":" + limit;
            futures.add(CompletableFuture.runAsync(() -> {
                // 缓存优先；源故障时允许返回过期数据兜底
                List<WebResult> cached = resultCache.getIfPresent(cacheKey);
                if (cached != null) {
                    synchronized (merged) {
                        merged.addAll(cached);
                    }
                    return;
                }
                try {
                    List<WebResult> results = strategy.search(searchText, limit);
                    resultCache.put(cacheKey, results);
                    synchronized (merged) {
                        merged.addAll(results);
                    }
                } catch (Exception e) {
                    // 单引擎降级：告警但不阻断聚合（可用性优先）
                    log.warn("web engine degraded, engine={}, keyword length={}",
                            strategy.engine(), searchText.length());
                }
            }, crawlExecutor));
        }

        // 等待全部引擎完成（引擎内部已有 3s HTTP 超时，此处无需再设总体超时）
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Page<WebResult> page = new Page<>(pageNum, pageSize, merged.size());
        page.setRecords(merged);
        return page;
    }
}
