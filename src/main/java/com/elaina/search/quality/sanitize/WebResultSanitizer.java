package com.elaina.search.quality.sanitize;
import com.elaina.search.quality.health.DeadLinkChecker;
import com.elaina.search.quality.health.QualityStats;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.text.UrlNormalizer;

import org.springframework.stereotype.Component;

/**
 * 网页结果清洗（A4.2）：跨引擎按 URL 规范化去重，再过滤确认失效的链接
 *
 * 同一页面常被 Bing/百度/搜狗同时返回，去重能显著提升聚合页可读性。
 *
 * @author elaina
 */
@Component
public class WebResultSanitizer implements SearchResultSanitizer<WebResult> {

    private final DeadLinkChecker deadLinkChecker;

    public WebResultSanitizer(DeadLinkChecker deadLinkChecker) {
        this.deadLinkChecker = deadLinkChecker;
    }

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.WEB.getValue());
    }

    @Override
    public List<WebResult> sanitize(List<WebResult> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<WebResult> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WebResult item : items) {
            String key = UrlNormalizer.normalize(item.url());
            if (key.isEmpty()) {
                stats.addDeadLink(1);
                continue;
            }
            if (!seen.add(key)) {
                stats.incrementDuplicate();
                continue;
            }
            unique.add(item);
        }
        if (unique.isEmpty()) {
            return List.of();
        }
        Set<String> deadKeys = deadLinkChecker.findDead(unique.stream().map(WebResult::url).toList());
        if (deadKeys.isEmpty()) {
            return unique;
        }
        List<WebResult> alive = new ArrayList<>();
        int removed = 0;
        for (WebResult item : unique) {
            if (deadKeys.contains(UrlNormalizer.normalize(item.url()))) {
                removed++;
                continue;
            }
            alive.add(item);
        }
        stats.addDeadLink(removed);
        return alive;
    }
}
