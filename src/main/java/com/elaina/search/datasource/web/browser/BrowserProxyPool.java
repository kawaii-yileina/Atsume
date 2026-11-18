package com.elaina.search.datasource.web.browser;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.config.search.CrawlerProperties;

import org.springframework.stereotype.Component;

/**
 * 浏览器代理池，按轮询选择代理；为空时使用配置的单一代理或直连。
 *
 * @author elaina
 */
@Component
public class BrowserProxyPool {

    private final List<String> proxies;

    private final AtomicInteger cursor = new AtomicInteger();

    public BrowserProxyPool(CrawlerProperties properties) {
        List<String> configured = properties.getBrowser().getProxies();
        List<String> normalized = new ArrayList<>();
        if (configured != null) {
            for (String proxy : configured) {
                if (proxy != null && !proxy.isBlank()) {
                    normalized.add(proxy.trim());
                }
            }
        }
        this.proxies = List.copyOf(normalized);
    }

    public int size() {
        return proxies.size();
    }

    public String next() {
        if (proxies.isEmpty()) {
            return null;
        }
        int index = Math.floorMod(cursor.getAndIncrement(), proxies.size());
        return proxies.get(index);
    }
}
