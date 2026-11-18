package com.elaina.search.service.impl.personal;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.app.SubscriptionProperties;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.manager.SubscriptionUpdateManager;
import com.elaina.search.mapper.personal.SubscriptionMapper;
import com.elaina.search.model.dto.subscription.SubscriptionAddRequest;
import com.elaina.search.model.entity.personal.Subscription;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.personal.SubscriptionVO;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.service.personal.SubscriptionService;
import com.elaina.search.service.personal.TasteProfileService;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * 订阅更新流实现（用户侧操作）
 * 巡检/diff 引擎在 manager 层（{@link SubscriptionUpdateManager}），
 * 本类只做用户态：订阅增删查、红点读写、权限与限流校验。
 *
 * @author elaina
 */
@Service
@Slf4j
public class SubscriptionServiceImpl implements SubscriptionService {

    /**
     * 可订阅的数据源白名单（实时源；post/user 是站内静态内容，不适合关键词盯梢）
     */
    private static final Set<String> SUBSCRIBABLE_TYPES = Set.of(
            SearchTypeEnum.ALBUM.getValue(),
            SearchTypeEnum.ILLUSTRATION.getValue(),
            SearchTypeEnum.PICTURE.getValue(),
            SearchTypeEnum.WEB.getValue());

    @Resource
    private SubscriptionMapper subscriptionMapper;

    @Resource
    private SensitiveWordManager sensitiveWordManager;

    @Resource
    private SubscriptionUpdateManager subscriptionUpdateManager;

    @Resource
    private TasteProfileService tasteProfileService;

    private final SubscriptionProperties properties;

    public SubscriptionServiceImpl(SubscriptionProperties properties) {
        this.properties = properties;
    }

    @Override
    public long addSubscription(SubscriptionAddRequest addRequest, long userId) {
        String type = StringUtils.trimToEmpty(addRequest.getSearchType()).toLowerCase();
        if (!SUBSCRIBABLE_TYPES.contains(type)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "该数据源不支持订阅");
        }
        String keyword = sensitiveWordManager.desensitize(StringUtils.trimToEmpty(addRequest.getKeyword()));
        if (keyword.isEmpty() || keyword.length() > 60) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "关键词无效");
        }
        Long count = subscriptionMapper.selectCount(
                new LambdaQueryWrapper<Subscription>().eq(Subscription::getUserId, userId));
        if (count != null && count >= properties.getMaxPerUser()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR,
                    "订阅数量已达上限（" + properties.getMaxPerUser() + "）");
        }
        Subscription subscription = new Subscription();
        subscription.setUserId(userId);
        subscription.setSearchType(type);
        subscription.setKeyword(keyword);
        subscription.setNewCount(0);
        subscription.setLastSeenKeys("[]");
        try {
            subscriptionMapper.insert(subscription);
            // 口味画像沉淀（旁路增强，失败静默）：订阅是长线偏好信号
            tasteProfileService.recordSearchKeyword(userId, keyword);
            return subscription.getId();
        } catch (DuplicateKeyException e) {
            // uk 幂等兜底：重复订阅返回已有 id
            Subscription existing = subscriptionMapper.selectOne(new LambdaQueryWrapper<Subscription>()
                    .eq(Subscription::getUserId, userId)
                    .eq(Subscription::getSearchType, type)
                    .eq(Subscription::getKeyword, keyword));
            if (existing == null) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "订阅失败");
            }
            return existing.getId();
        }
    }

    @Override
    public List<SubscriptionVO> listMine(long userId) {
        return subscriptionMapper.selectList(new LambdaQueryWrapper<Subscription>()
                        .eq(Subscription::getUserId, userId)
                        .orderByDesc(Subscription::getNewCount)
                        .orderByDesc(Subscription::getUpdateTime))
                .stream().map(this::toVO).toList();
    }

    @Override
    public boolean removeSubscription(long id, long userId) {
        Subscription subscription = mustGetOwned(id, userId);
        return subscriptionMapper.deleteById(subscription.getId()) > 0;
    }

    @Override
    public boolean markRead(long id, long userId) {
        Subscription subscription = mustGetOwned(id, userId);
        if (subscription.getNewCount() == null || subscription.getNewCount() == 0) {
            return true;
        }
        Subscription update = new Subscription();
        update.setId(subscription.getId());
        update.setNewCount(0);
        return subscriptionMapper.updateById(update) > 0;
    }

    @Override
    public SubscriptionVO checkNow(long id, long userId) {
        Subscription subscription = mustGetOwned(id, userId);
        // 巡检引擎在 manager 层执行（含拉取 + diff + 落库）
        subscriptionUpdateManager.pollOne(subscription);
        return toVO(subscriptionMapper.selectById(id));
    }

    @Override
    public long unreadCount(long userId) {
        return subscriptionMapper.selectList(new LambdaQueryWrapper<Subscription>()
                        .eq(Subscription::getUserId, userId)
                        .gt(Subscription::getNewCount, 0))
                .size();
    }

    @Override
    public void pollDueSubscriptions() {
        subscriptionUpdateManager.pollDueSubscriptions();
    }

    /**
     * 水平越权防护：只能操作自己的订阅
     */
    private Subscription mustGetOwned(long id, long userId) {
        Subscription subscription = subscriptionMapper.selectById(id);
        if (subscription == null || subscription.getUserId() == null || subscription.getUserId() != userId) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "订阅不存在");
        }
        return subscription;
    }

    private SubscriptionVO toVO(Subscription subscription) {
        return SubscriptionVO.builder()
                .id(subscription.getId())
                .searchType(subscription.getSearchType())
                .keyword(subscription.getKeyword())
                .newCount(subscription.getNewCount() == null ? 0 : subscription.getNewCount())
                .lastSyncTime(subscription.getLastSyncTime())
                .build();
    }
}
