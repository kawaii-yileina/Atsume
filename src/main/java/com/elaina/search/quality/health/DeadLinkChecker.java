package com.elaina.search.quality.health;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.elaina.search.config.search.CrawlerProperties;
import com.elaina.search.config.search.QualityProperties;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlRejectedException;
import com.elaina.search.utils.http.policy.UrlSafety;
import com.elaina.search.utils.text.UrlNormalizer;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 死链探测器（A4.2）
 *
 * 只把明确的 404/410 判定为死链；超时、连接失败、403、405、重定向一律保留结果。
 * 探测跑在爬虫线程池，整页共享一个时间预算，超预算立即返回，保证搜索响应时间不被拖垮。
 *
 * 安全：探测前用 {@link SsrfUtils} 校验主机解析结果必须全部为公网地址，
 * 且只探测 80/443 端口，避免该能力被用来嗅探内网或扫描端口。
 *
 * @author elaina
 */
@Component
@Slf4j
public class DeadLinkChecker {

    /**
     * 参与探测的 URL 长度上限：超长地址直接视为无效，不进入 DNS 与 HTTP 调用
     */
    private static final int MAX_URL_LENGTH = 2048;

    /**
     * 死链探测策略：只允许 http/https 公网地址；端口限制在调用处单独判断。
     */
    private static final UrlPolicy DEAD_LINK_POLICY =
            UrlPolicy.builder(UrlMessages.of("链接地址")).build();

    private final QualityProperties properties;

    private final String userAgent;

    private final Executor crawlExecutor;

    private final HttpClient httpClient;

    /**
     * key = 规范化 URL，value = 是否死链（只缓存明确结论，超时异常不缓存）
     */
    private final Cache<String, Boolean> deadCache;

    public DeadLinkChecker(QualityProperties properties,
                           CrawlerProperties crawlerProperties,
                           @Qualifier("crawlExecutor") Executor crawlExecutor) {
        this.properties = properties;
        this.userAgent = crawlerProperties.getUserAgent();
        this.crawlExecutor = crawlExecutor;
        QualityProperties.DeadLink config = properties.getDeadLink();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(50, config.getTimeoutMillis())))
                // 不跟随重定向：重定向目标可能是内网地址（SSRF 防护）
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.deadCache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(Math.max(1, config.getCacheMinutes())))
                .maximumSize(5000)
                .build();
    }

    /**
     * 是否启用死链过滤
     */
    public boolean isEnabled() {
        return properties.getDeadLink().isEnabled();
    }

    /**
     * 在时间预算内探测一批原始 URL
     *
     * @param rawUrls 原始结果地址
     * @return 确认失效的规范化 URL 集合（调用方用同样的规范化规则比对）
     */
    public Set<String> findDead(Collection<String> rawUrls) {
        if (!isEnabled() || rawUrls == null || rawUrls.isEmpty()) {
            return Set.of();
        }
        Set<String> dead = new HashSet<>();
        Map<String, CompletableFuture<Boolean>> tasks = new HashMap<>();
        for (String rawUrl : rawUrls) {
            String key = UrlNormalizer.normalize(rawUrl);
            if (key.isEmpty()) {
                continue;
            }
            Boolean cached = deadCache.getIfPresent(key);
            if (cached != null) {
                if (cached) {
                    dead.add(key);
                }
                continue;
            }
            tasks.put(key, CompletableFuture.supplyAsync(() -> check(rawUrl, key), crawlExecutor));
        }
        if (!tasks.isEmpty()) {
            try {
                CompletableFuture.allOf(tasks.values().toArray(new CompletableFuture[0]))
                        .get(properties.getDeadLink().getBudgetMillis(), TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                // 超预算立即放弃：取消未完成任务，释放共享爬虫线程池
                for (CompletableFuture<Boolean> task : tasks.values()) {
                    task.cancel(true);
                }
                log.debug("dead-link check exceeded budget, pending={}", tasks.size());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                log.debug("dead-link check failed, reason={}", e.getClass().getSimpleName());
            }
        }
        for (Map.Entry<String, CompletableFuture<Boolean>> entry : tasks.entrySet()) {
            CompletableFuture<Boolean> task = entry.getValue();
            if (task.isCancelled()) {
                continue;
            }
            try {
                if (Boolean.TRUE.equals(task.getNow(null))) {
                    dead.add(entry.getKey());
                }
            } catch (RuntimeException e) {
                // 任务异常结束按"未失效"处理，不影响其余结果
                log.debug("dead-link task skipped, reason={}", e.getClass().getSimpleName());
            }
        }
        return dead;
    }

    /**
     * 单条探测：只有 404/410 判定为死链
     */
    private boolean check(String rawUrl, String normalizedKey) {
        if (rawUrl == null || rawUrl.length() > MAX_URL_LENGTH) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim().replace(" ", "%20"));
        } catch (IllegalArgumentException e) {
            return false;
        }
        // 协议和 SSRF 交给统一的 URL 安全组件
        try {
            UrlSafety.require(uri, DEAD_LINK_POLICY);
        } catch (UrlRejectedException e) {
            log.debug("skip dead-link check, unsafe url, reason={}", e.reason());
            return false;
        }
        int port = uri.getPort();
        // 只探测标准端口，避免沦为端口扫描工具
        if (port != -1 && port != 80 && port != 443) {
            return false;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .timeout(Duration.ofMillis(Math.max(50, properties.getDeadLink().getTimeoutMillis())))
                    .header("User-Agent", userAgent)
                    .build();
            int status = httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            boolean dead = status == 404 || status == 410;
            deadCache.put(normalizedKey, dead);
            return dead;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // 网络异常/超时不代表页面不存在（大量站点屏蔽 HEAD 或限流）
            log.debug("dead-link probe failed, reason={}", e.getClass().getSimpleName());
        }
        return false;
    }
}
