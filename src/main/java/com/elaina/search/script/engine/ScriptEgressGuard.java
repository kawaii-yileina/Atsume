package com.elaina.search.script.engine;

import java.time.Duration;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.HostRateLimiter;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * 脚本出网护栏（A4.1 §9.3 L2）：每主机限速 + 响应缓存
 * 与脚本执行实例无关、由引擎共享，从而对同一主机的所有执行统一限速。
 * 单次执行请求数上限由 {@link ScriptHttpClient} 的实例计数器保证。
 *
 * @author elaina
 */
public class ScriptEgressGuard {

    /**
     * 响应缓存总内存上限（按字符数近似，1 字符约 2 字节）。
     *
     * 单条响应最大可达 5MB，只限制条数会在极端情况下放入远超堆大小的内容，
     * 所以按总权重限制缓存占用。
     */
    private static final long RESPONSE_CACHE_MAX_WEIGHT = 24L * 1024 * 1024;

    /**
     * 单条响应超过 512K 字符（约 1MB）就不缓存：重复拉取比 OOM 更可接受。
     */
    private static final int RESPONSE_CACHE_MAX_ENTRY_CHARS = 512 * 1024;

    private final ScriptProperties properties;

    private final HostRateLimiter hostRateLimiter;

    private final Cache<String, CachedBody> responseCache;

    public ScriptEgressGuard(ScriptProperties properties) {
        this.properties = properties;
        int ttlSeconds = Math.max(properties.getEgressCacheTtlSeconds(), 0);
        this.responseCache = Caffeine.<String, CachedBody>newBuilder()
                .maximumWeight(RESPONSE_CACHE_MAX_WEIGHT)
                .weigher((String key, CachedBody body) -> (int) Math.min(Integer.MAX_VALUE,
                        (long) (key.length() + body.body().length()) * 2))
                .expireAfterWrite(Duration.ofSeconds(Math.max(ttlSeconds, 1)))
                .build();
        // 按主机限速的令牌桶随空闲过期，避免长时间运行后每个访问过的域名都留下一个对象
        this.hostRateLimiter = new HostRateLimiter(properties.getEgressMaxPerHostPerSecond(),
                HostRateLimiter.DEFAULT_WAIT_MILLIS, HostRateLimiter.DEFAULT_MAX_HOSTS);
    }

    /**
     * 获取主机令牌；超出限速返回 false
     */
    public boolean tryAcquire(String host) {
        return hostRateLimiter.tryAcquire(host);
    }

    public CachedBody getCached(String key) {
        return properties.getEgressCacheTtlSeconds() <= 0 ? null : responseCache.getIfPresent(key);
    }

    public void cache(String key, int status, String body) {
        cache(key, status, body, Map.of());
    }

    public void cache(String key, int status, String body, Map<String, String> headers) {
        if (properties.getEgressCacheTtlSeconds() > 0
                && body != null && body.length() <= RESPONSE_CACHE_MAX_ENTRY_CHARS) {
            responseCache.put(key, new CachedBody(status, body, headers == null ? Map.of() : headers));
        }
    }

    /**
     * 缓存响应（状态 + 体 + 响应头）；脚本分页依赖响应头（如 X-WP-TotalPages），命中缓存时同样返回
     */
    public record CachedBody(int status, String body, Map<String, String> headers) {
    }
}
