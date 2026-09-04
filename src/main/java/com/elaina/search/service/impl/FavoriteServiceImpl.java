package com.elaina.search.service.impl;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.mapper.FavoriteItemMapper;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.entity.FavoriteItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.service.FavoriteService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跨源收藏服务实现
 * <p>并发方案：uk_user_content 联合唯一索引 + DuplicateKeyException 幂等兜底（与点赞/收藏同套路）。</p>
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FavoriteServiceImpl extends ServiceImpl<FavoriteItemMapper, FavoriteItem>
        implements FavoriteService {

    private final SensitiveWordManager sensitiveWordManager;

    /**
     * 允许收藏的内容类型白名单（必须是注册表可产出或平台自有内容）
     */
    private static final Set<String> ALLOWED_TYPES = Set.of(
            SearchTypeEnum.POST.getValue(),
            SearchTypeEnum.USER.getValue(),
            SearchTypeEnum.PICTURE.getValue(),
            SearchTypeEnum.WEB.getValue(),
            "album",
            "illustration"
    );

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long addFavorite(FavoriteAddRequest addRequest, long userId) {
        // 1. 类型白名单 + tag 归一脱敏（异站 tag 统一为小写去重词表）
        ThrowUtils.throwIf(!ALLOWED_TYPES.contains(addRequest.getContentType()),
                ErrorCode.PARAMS_ERROR, "不支持收藏该类型内容");
        List<String> normalizedTags = sensitiveWordManager.desensitizeAll(
                        addRequest.getTags() == null ? List.of() : addRequest.getTags())
                .stream()
                .map(tag -> StrUtil.trimToEmpty(tag).toLowerCase())
                .filter(StrUtil::isNotEmpty)
                .distinct()
                .limit(10)
                .toList();

        FavoriteItem item = new FavoriteItem();
        item.setUserId(userId);
        item.setContentType(addRequest.getContentType());
        item.setSource(StrUtil.trimToEmpty(addRequest.getSource()));
        item.setContentKey(addRequest.getContentKey());
        item.setTitle(StrUtil.trim(addRequest.getTitle()));
        item.setCoverUrl(addRequest.getCoverUrl());
        item.setDetailUrl(addRequest.getDetailUrl());
        item.setTags(com.elaina.search.model.enums.SearchTypeEnum.toJsonTags(normalizedTags));
        try {
            this.save(item);
            return item.getId();
        } catch (DuplicateKeyException e) {
            // 重复收藏幂等返回：查出已有记录 id
            FavoriteItem existing = this.getOne(new QueryWrapper<FavoriteItem>()
                    .eq("userId", userId)
                    .eq("contentType", addRequest.getContentType())
                    .eq("contentKey", addRequest.getContentKey()));
            log.info("duplicate favorite ignored, userId={}, type={}, key={}",
                    userId, addRequest.getContentType(), StringUtils.abbreviate(addRequest.getContentKey(), 64));
            return existing == null ? 0L : existing.getId();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeFavorite(long id, long userId) {
        // 水平越权防护：仅能删自己的收藏
        FavoriteItem item = this.getById(id);
        ThrowUtils.throwIf(item == null, ErrorCode.NOT_FOUND_ERROR);
        ThrowUtils.throwIf(!Objects.equals(item.getUserId(), userId), ErrorCode.NO_AUTH_ERROR);
        return this.removeById(id);
    }

    @Override
    public IPage<FavoriteItem> listMyFavorites(long userId, String contentType, long current, long pageSize) {
        QueryWrapper<FavoriteItem> queryWrapper = new QueryWrapper<FavoriteItem>()
                .eq("userId", userId)
                .orderByDesc("createTime");
        if (StringUtils.isNotBlank(contentType)) {
            queryWrapper.eq("contentType", contentType);
        }
        return this.page(new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), queryWrapper);
    }
}
