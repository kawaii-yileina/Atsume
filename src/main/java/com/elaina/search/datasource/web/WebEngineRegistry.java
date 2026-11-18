package com.elaina.search.datasource.web;
import com.elaina.search.datasource.DataSourceRegistry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 搜索引擎注册器（注册器模式）
 * 与 DataSourceRegistry 同思路：注入 List&lt;WebEngineStrategy&gt; 自动发现全部引擎策略，
 * 新增引擎（如后续的官方 API 策略）零修改接入本类与 WebSearchDataSource。
 *
 * @author elaina
 */
@Component
@Slf4j
public class WebEngineRegistry {

    private final List<WebEngineStrategy> strategies;

    private volatile Map<String, WebEngineStrategy> engineMap = Collections.emptyMap();

    public WebEngineRegistry(List<WebEngineStrategy> strategies) {
        this.strategies = strategies;
    }

    @PostConstruct
    public void doInit() {
        Map<String, WebEngineStrategy> map = new LinkedHashMap<>();
        for (WebEngineStrategy strategy : strategies) {
            WebEngineStrategy previous = map.putIfAbsent(strategy.engine(), strategy);
            if (previous != null) {
                throw new IllegalStateException("重复的搜索引擎注册: " + strategy.engine());
            }
        }
        this.engineMap = Collections.unmodifiableMap(map);
        log.info("WebEngineRegistry initialized, engines={}", map.keySet());
    }

    /**
     * 已注册引擎清单
     */
    public List<WebEngineStrategy> getEngines() {
        return List.copyOf(engineMap.values());
    }

    /**
     * 按引擎名取策略（预留：官方 API 策略可按配置切换）
     */
    public WebEngineStrategy getEngine(String engine) {
        return engineMap.get(engine);
    }
}
