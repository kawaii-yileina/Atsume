package com.elaina.search.quality.health;

import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.search.SourceHealthVO;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import org.springframework.stereotype.Component;

/**
 * 来源健康分服务（A4.2）：把脚本源的连续失败次数换算成健康分与降级状态
 *
 * 只统计当前用户可见的脚本；内置数据源（网页/帖子/用户/图片）暂无独立健康计数，不在此展示。
 *
 * @author elaina
 */
@Component
public class SourceHealthService {

    /**
     * 每次连续失败扣减的健康分
     */
    private static final int SCORE_STEP = 25;

    private static final int SCORE_MAX = 100;

    private static final String STATUS_DEGRADED = "DEGRADED";

    private static final String STATUS_UNAVAILABLE = "UNAVAILABLE";

    private final ScriptRegistry scriptRegistry;

    private final SearchProperties searchProperties;

    public SourceHealthService(ScriptRegistry scriptRegistry, SearchProperties searchProperties) {
        this.scriptRegistry = scriptRegistry;
        this.searchProperties = searchProperties;
    }

    /**
     * 当前上下文中所有达到降级阈值的来源
     */
    public List<SourceHealthVO> degradedSources(SearchContext context) {
        int threshold = Math.max(1, searchProperties.getFailureSkipThreshold());
        long cooldownMillis = Math.max(0, searchProperties.getFailureSkipCooldownMinutes()) * 60_000L;
        List<SourceHealthVO> result = new ArrayList<>();
        for (ScriptDefinition definition : scriptRegistry.getAccessibleDefinitions(context)) {
            String name = definition.meta().getName();
            int failures = scriptRegistry.failureCount(name);
            if (failures < threshold) {
                continue;
            }
            String displayName = definition.meta().getDisplayName();
            if (displayName == null || displayName.isBlank()) {
                displayName = name;
            }
            // 正在冷却表示本轮会被跳过；已过冷却则允许重试，只标记为观察状态
            boolean coolingDown = scriptRegistry.isCoolingDown(name, threshold, cooldownMillis);
            String status = coolingDown ? STATUS_UNAVAILABLE : STATUS_DEGRADED;
            result.add(new SourceHealthVO(definition.meta().getSearchType(), name, displayName,
                    Math.max(0, SCORE_MAX - failures * SCORE_STEP), status, failures));
        }
        return List.copyOf(result);
    }

    /**
     * 指定类型下达到降级阈值的来源
     */
    public List<SourceHealthVO> degradedSources(String type, SearchContext context) {
        if (type == null) {
            return List.of();
        }
        return degradedSources(context).stream()
                .filter(item -> type.equals(item.type()))
                .toList();
    }
}
