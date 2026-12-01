package com.elaina.search.script.engine;

import java.util.Map;

import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.cache.CacheName;
import com.elaina.search.cache.CacheWeighable;
import com.elaina.search.cache.TypedCache;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.HostRateLimiter;

/**
 * 脚本出网护栏（A4.1 §9.3 L2）：每主机限速 + 响应缓存
 * 与脚本执行实例无关、由引擎共享，从而对同一主机的所有执行统一限速。
 * 单次执行请求数上限由 {@link ScriptHttpClient} 的实例计数器保证。
 *
 * @author elaina
 */
public class ScriptEgressGuard {

    /**
     * 单条响应超过 512K 字符（约 1MB）就不缓存：重复拉取比 OOM 更可接受。
     */
    private static final int RESPONSE_CACHE_MAX_ENTRY_CHARS = 512 * 1024;

    private final HostRateLimiter hostRateLimiter;

    private final TypedCache<CachedBody> responseCache;

    public ScriptEgressGuard(ScriptProperties properties, AtsumeCacheManager cacheManager) {
        this.responseCache = cacheManager.get(CacheName.SCRIPT_RESPONSE);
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
        return responseCache.get(key);
    }

    public void cache(String key, int status, String body) {
        cache(key, status, body, Map.of());
    }

    public void cache(String key, int status, String body, Map<String, String> headers) {
        if (body != null && body.length() <= RESPONSE_CACHE_MAX_ENTRY_CHARS) {
            responseCache.put(key, new CachedBody(status, body, headers == null ? Map.of() : headers));
        }
    }

    /**
     * 缓存响应（状态 + 体 + 响应头）；脚本分页依赖响应头（如 X-WP-TotalPages），命中缓存时同样返回。
     */
    public record CachedBody(int status, String body, Map<String, String> headers)
            implements CacheWeighable {

        @Override
        public long cacheWeight() {
            return body == null ? 0 : body.length();
        }
    }
}
