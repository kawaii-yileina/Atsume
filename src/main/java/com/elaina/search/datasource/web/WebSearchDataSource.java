package com.elaina.search.datasource.web;

import com.elaina.search.datasource.web.engine.WebEngineRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.script.engine.ScriptCookieStore;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 网页搜索数据源，按搜索引擎聚合结果，支持用户会话 Cookie 和验证码挑战。
 *
 * @author elaina
 */
@Component
@Slf4j
public class WebSearchDataSource implements TypedDataSource<WebResult> {

    private final WebEngineRegistry webEngineRegistry;

    private final CrawlerProperties crawlerProperties;

    private final Executor crawlExecutor;

    private final ScriptCookieStore cookieStore;

    private volatile Cache<String, List<WebResult>> resultCache;

    public WebSearchDataSource(WebEngineRegistry webEngineRegistry,
                               CrawlerProperties crawlerProperties,
                               @Qualifier("crawlExecutor") Executor crawlExecutor,
                               ScriptCookieStore cookieStore) {
        this.webEngineRegistry = webEngineRegistry;
        this.crawlerProperties = crawlerProperties;
        this.crawlExecutor = crawlExecutor;
        this.cookieStore = cookieStore;
    }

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
        return doSearch(searchText, pageNum, pageSize, SearchContext.anonymous());
    }

    @Override
    public IPage<WebResult> doSearch(String searchText, long pageNum, long pageSize,
                                     SearchContext context) {
        int limit = (int) Math.min(pageSize, 20);
        List<WebResult> merged = new ArrayList<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (WebEngineStrategy strategy : webEngineRegistry.getEngines()) {
            WebEngineRequest request = engineRequest(strategy, context);
            String cacheKey = strategy.engine() + ":" + searchText + ":" + limit
                    + request.cacheSuffix();
            futures.add(CompletableFuture.runAsync(() -> {
                List<WebResult> cached = resultCache.getIfPresent(cacheKey);
                if (cached != null) {
                    synchronized (merged) {
                        merged.addAll(cached);
                    }
                    return;
                }
                try {
                    List<WebResult> results = strategy.search(searchText, limit, request);
                    resultCache.put(cacheKey, results);
                    synchronized (merged) {
                        merged.addAll(results);
                    }
                } catch (Exception e) {
                    log.warn("web engine degraded, engine={}, keyword length={}",
                            strategy.engine(), searchText.length());
                }
            }, crawlExecutor));
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Page<WebResult> page = new Page<>(pageNum, pageSize, merged.size());
        page.setRecords(merged);
        return page;
    }

    /**
     * 收集 AI 重排候选，保留各引擎来源并去重。
     */
    public List<WebResult> collectRerankCandidates(String searchText, long pageNum,
                                                   SearchContext context) {
        int limit = 20;
        List<WebResult> merged = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (WebEngineStrategy strategy : webEngineRegistry.getEngines()) {
            WebEngineRequest request = engineRequest(strategy, context);
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    List<WebResult> results = strategy.search(searchText, limit, request);
                    if (results != null) {
                        merged.addAll(results);
                    }
                } catch (RuntimeException e) {
                    log.warn("rerank candidate engine failed, engine={}, reason={}",
                            strategy.engine(), e.getClass().getSimpleName());
                }
            }, crawlExecutor));
        }
        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .get(8, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            futures.forEach(future -> future.cancel(true));
            log.warn("rerank candidate collection budget exhausted, engines={}", futures.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
            log.warn("rerank candidate collection partial failure, reason={}",
                    e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
        }
        List<WebResult> deduped = new ArrayList<>();
        java.util.Set<String> urls = new java.util.HashSet<>();
        for (WebResult item : merged) {
            if (item == null || item.url() == null || !urls.add(item.url())) {
                continue;
            }
            deduped.add(item);
        }
        int max = 30;
        return deduped.size() > max ? new ArrayList<>(deduped.subList(0, max)) : deduped;
    }

    private WebEngineRequest engineRequest(WebEngineStrategy strategy, SearchContext context) {
        Long userId = context == null ? null : context.userId();
        if (userId == null) {
            return new WebEngineRequest(null, "", "",
                    context == null ? null : context.challenges());
        }
        String engine = strategy.engine();
        return new WebEngineRequest(userId, cookieStore.cookieHeader(engine, userId),
                cookieStore.userAgent(engine, userId),
                context == null ? null : context.challenges());
    }
}
