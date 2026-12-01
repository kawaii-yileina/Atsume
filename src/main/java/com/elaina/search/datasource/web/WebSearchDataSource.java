package com.elaina.search.datasource.web;

import com.elaina.search.datasource.web.engine.WebEngineRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.PageRequest;
import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.datasource.SearchQuery;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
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

    /**
     * 每个引擎单次取回的候选条数。引擎本身一次只解析一页 SERP（通常 10 条左右），
     * 这里给一个统一上限，既不会漏掉一页里的结果，也避免被超大 pageSize 放大抓取成本。
     */
    private static final int RESULTS_PER_ENGINE = 30;

    /**
     * 单页最大条数，复用通用分页上限，防止前端传入极端值导致本地切片下标溢出。
     */
    private static final int RESULTS_PER_PAGE_MAX = (int) PageRequest.MAX_PAGE_SIZE;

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
    public IPage<WebResult> doSearch(SearchQuery query) {
        String searchText = query.searchText();
        SearchContext context = query.context();
        long pageNum = Math.max(1L, Math.min(query.pageNum(), PageRequest.MAX_CURRENT));
        long pageSize = Math.max(1L, Math.min(query.pageSize(), RESULTS_PER_PAGE_MAX));
        // 每个引擎一次只给一页搜索结果，没有翻页参数；这里固定取满一屏候选，
        // 由本地按 pageNum 切片。同一查询多次翻页都命中同一份缓存，不会重复抓取。
        int limit = RESULTS_PER_ENGINE;
        Map<String, List<WebResult>> byEngine = new ConcurrentHashMap<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (WebEngineStrategy strategy : webEngineRegistry.getEngines()) {
            WebEngineRequest request = engineRequest(strategy, context);
            // 缓存键由引擎名、关键词、取数上限和会话后缀组成：引擎要隔离，各自结果不同；
            // cacheSuffix 区分匿名与带验证 Cookie 的会话，两类抓取结果不会混用。
            String cacheKey = strategy.engine() + ":" + searchText + ":" + limit
                    + request.cacheSuffix();
            futures.add(CompletableFuture.runAsync(() -> {
                List<WebResult> cached = resultCache.getIfPresent(cacheKey);
                if (cached != null) {
                    byEngine.put(strategy.engine(), cached);
                    return;
                }
                try {
                    List<WebResult> results = strategy.search(searchText, limit, request);
                    resultCache.put(cacheKey, results);
                    byEngine.put(strategy.engine(), results);
                } catch (Exception e) {
                    log.warn("web engine degraded, engine={}, keyword length={}",
                            strategy.engine(), searchText.length());
                }
            }, crawlExecutor));
        }

        // 这里用不带超时的 join：各引擎自身的 HTTP 客户端已有连接和读取超时兜底，
        // 单引擎任务内部也吞掉异常，所以等待的边界就是各引擎的调用耗时。若在上层再加超时，
        // 对 allOf 的 future 调用 cancel 也未必能立刻中断阻塞中的 IO 任务，
        // 反而可能让线程池里留下继续运行的孤儿任务。
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        // 按引擎注册顺序合并并按 URL 去重：并发任务完成顺序不固定，若直接按完成顺序追加，
        // 同一查询两次翻页的合并顺序会不同，第 2 页可能重复第 1 页的内容。
        List<WebResult> merged = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();
        for (WebEngineStrategy strategy : webEngineRegistry.getEngines()) {
            for (WebResult result : byEngine.getOrDefault(strategy.engine(), List.of())) {
                String key = result.url() == null ? "" : result.url();
                if (seenUrls.add(key)) {
                    merged.add(result);
                }
            }
        }

        // 引擎只返回固定一屏候选，这里按本地页码切片；总条数用合并后的候选数。
        long from = (pageNum - 1) * pageSize;
        List<WebResult> records = from >= merged.size() ? List.of()
                : merged.subList((int) from, (int) Math.min(merged.size(), from + pageSize));
        Page<WebResult> page = new Page<>(pageNum, pageSize, merged.size());
        page.setRecords(new ArrayList<>(records));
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
        // AI 重排是附加能力，不能为了等慢引擎拖住整个回答，所以总预算固定 8 秒：
        // 超时后尽力取消剩余 future 并保留已拿到的候选。取消只是给任务一个中断信号，
        // 卡在网络 IO 上的任务未必立刻停止，因此这里只保证方法按时返回。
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
        // 不同引擎常返回同一链接，按 URL 去重保留首次出现的来源。
        // 上限 30 条是给重排模型的输入预算：候选再多边际收益很低，反而拉高模型耗时和费用。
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
        CaptchaChallengeCollector challenges = context == null ? null : context.challenges();
        String engine = strategy.engine();
        return new WebEngineRequest(host -> cookieStore.cookieHeader(engine, host),
                cookieStore.userAgent(engine), challenges, cookieStore.sessionSuffix(engine));
    }
}
