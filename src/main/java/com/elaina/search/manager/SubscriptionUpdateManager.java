package com.elaina.search.manager;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.app.SubscriptionLimits;
import com.elaina.search.config.app.SubscriptionProperties;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.mapper.personal.SubscriptionMapper;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.model.entity.personal.Subscription;
import com.elaina.search.utils.text.JsonUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

/**
 * 订阅巡检管理器（创新特性②的引擎部分）
 * diff 方案：只存"最近一页条目键"快照（无需全量历史），
 * 新增 = 当前页键 - 快照键；快照随每次巡检滚动为最新一页（容量 snapshotSize）。
 * 分层说明：本类在 manager 层，被 service 调用；直接依赖 datasource 属合法依赖方向
 * （与 {@link SearchFacade} 同层同权）。
 *
 * @author elaina
 */
@Component
@Slf4j
public class SubscriptionUpdateManager {

    /**
     * 未读计数上限（防瞬时大 diff 刷出离谱红点）
     */
    private static final int MAX_NEW_COUNT = 99;

    @Resource
    private SubscriptionMapper subscriptionMapper;

    @Resource
    private DataSourceRegistry dataSourceRegistry;

    private final SubscriptionProperties properties;

    public SubscriptionUpdateManager(SubscriptionProperties properties) {
        this.properties = properties;
    }

    /**
     * 巡检所有到期订阅（单订阅失败隔离，不影响其余）
     */
    public void pollDueSubscriptions() {
        if (!properties.isEnabled()) {
            return;
        }
        LocalDateTime dueBefore = LocalDateTime.now().minusMinutes(SubscriptionLimits.POLL_INTERVAL_MINUTES);
        List<Subscription> dueList = subscriptionMapper.selectList(new LambdaQueryWrapper<Subscription>()
                .and(wrapper -> wrapper
                        .isNull(Subscription::getLastSyncTime)
                        .or()
                        .lt(Subscription::getLastSyncTime, dueBefore)));
        for (Subscription subscription : dueList) {
            try {
                pollOne(subscription);
            } catch (Exception e) {
                log.warn("subscription poll failed, id={}, type={}, reason={}",
                        subscription.getId(), subscription.getSearchType(), e.getMessage());
            }
        }
        if (!dueList.isEmpty()) {
            log.info("subscription poll done, checked={}", dueList.size());
        }
    }

    /**
     * 巡检单个订阅：拉最新一页 → 与快照 diff → 更新红点与快照
     */
    public synchronized void pollOne(Subscription subscription) {
        TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(subscription.getSearchType());
        if (dataSource == null) {
            return;
        }
        IPage<?> page = dataSource.doSearch(subscription.getKeyword(), 1, 10);
        List<?> records = page.getRecords() == null ? List.of() : page.getRecords();
        List<String> currentKeys = records.stream().map(this::extractKey).distinct().toList();

        Set<String> seen = parseSeenKeys(subscription.getLastSeenKeys());
        long fresh = currentKeys.stream().filter(key -> !seen.contains(key)).count();

        Subscription update = new Subscription();
        update.setId(subscription.getId());
        update.setLastSyncTime(LocalDateTime.now());
        // 快照滚动为最新一页；首检仅建立基线（seen 为空），避免刚订阅就满屏红点
        update.setLastSeenKeys(JsonUtils.toJson(
                currentKeys.stream().limit(SubscriptionLimits.SNAPSHOT_SIZE).toList()));
        if (!seen.isEmpty() && fresh > 0) {
            int newCount = Math.min(MAX_NEW_COUNT,
                    (subscription.getNewCount() == null ? 0 : subscription.getNewCount()) + (int) fresh);
            update.setNewCount(newCount);
            log.info("subscription updated, id={}, keyword={}, fresh={}", subscription.getId(),
                    subscription.getKeyword(), fresh);
        }
        subscriptionMapper.updateById(update);
    }

    /**
     * 条目键提取：跨模型统一"内容唯一键"（优先原帖地址，退化直链；无结构信息时 JSON 摘要兜底）
     */
    private String extractKey(Object item) {
        if (item instanceof GalleryItem galleryItem) {
            return StringUtils.defaultIfBlank(galleryItem.getSourceUrl(), galleryItem.getUrl());
        }
        if (item instanceof Picture picture) {
            return picture.getUrl();
        }
        if (item instanceof WebResult webResult) {
            return webResult.url();
        }
        String json = JsonUtils.toJson(item);
        // 超长 JSON 用 MD5 摘要压缩键长度；Spring 自带实现，避免为这一个方法引入额外加密依赖
        return json.length() > 300
                ? DigestUtils.md5DigestAsHex(json.getBytes(StandardCharsets.UTF_8))
                : json;
    }

    private Set<String> parseSeenKeys(String json) {
        if (StringUtils.isBlank(json)) {
            return Set.of();
        }
        try {
            return new HashSet<>(JsonUtils.toList(json, String.class));
        } catch (Exception e) {
            return Set.of();
        }
    }
}
