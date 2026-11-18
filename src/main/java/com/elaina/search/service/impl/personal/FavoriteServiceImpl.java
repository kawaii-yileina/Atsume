package com.elaina.search.service.impl.personal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import cn.hutool.core.util.StrUtil;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.utils.security.FavoriteKeyUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.mapper.personal.FavoriteItemMapper;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.personal.FavoriteItemVO;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.TasteProfileService;

import com.elaina.search.utils.text.JsonUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 跨源收藏服务实现
 * 并发方案：uk_user_content 联合唯一索引 + DuplicateKeyException 幂等兜底（与点赞/收藏同套路）。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FavoriteServiceImpl extends ServiceImpl<FavoriteItemMapper, FavoriteItem>
        implements FavoriteService {

    private final SensitiveWordManager sensitiveWordManager;

    private final TasteProfileService tasteProfileService;

    /**
     * 允许收藏的内容类型白名单（必须是注册表可产出或平台自有内容）
     */
    private static final Set<String> ALLOWED_TYPES = Set.of(
            SearchTypeEnum.POST.getValue(),
            SearchTypeEnum.USER.getValue(),
            SearchTypeEnum.PICTURE.getValue(),
            SearchTypeEnum.WEB.getValue(),
            SearchTypeEnum.ALBUM.getValue(),
            SearchTypeEnum.ILLUSTRATION.getValue(),
            SearchTypeEnum.NOVEL.getValue(),
            SearchTypeEnum.COMIC.getValue(),
            SearchTypeEnum.ANIME.getValue(),
            SearchTypeEnum.DRAMA.getValue()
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
        item.setTags(SearchTypeEnum.toJsonTags(normalizedTags));
        try {
            this.save(item);
            // 口味画像沉淀（旁路增强，失败静默）：收藏标签是强偏好信号
            if (!normalizedTags.isEmpty()) {
                tasteProfileService.recordFavoriteTags(userId, normalizedTags);
            }
            return item.getId();
        } catch (DuplicateKeyException e) {
            // 重复收藏幂等返回：查出已有记录 id
            FavoriteItem existing = this.getOne(new LambdaQueryWrapper<FavoriteItem>()
                    .eq(FavoriteItem::getUserId, userId)
                    .eq(FavoriteItem::getContentType, addRequest.getContentType())
                    .eq(FavoriteItem::getContentKey, addRequest.getContentKey()));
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
        LambdaQueryWrapper<FavoriteItem> queryWrapper = new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getUserId, userId)
                .orderByDesc(FavoriteItem::getCreateTime);
        if (StringUtils.isNotBlank(contentType)) {
            queryWrapper.eq(FavoriteItem::getContentType, contentType);
        }
        return this.page(new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), queryWrapper);
    }

    @Override
    public FavoriteItemVO toVo(FavoriteItem item) {
        if (item == null) {
            return null;
        }
        // 历史数据可能存在空值或非法 JSON：解析失败按空标签处理，避免整页报错
        List<String> tags = List.of();
        if (StrUtil.isNotBlank(item.getTags())) {
            try {
                tags = JsonUtils.toList(item.getTags(), String.class).stream()
                        .filter(StrUtil::isNotBlank)
                        .map(String::trim)
                        .filter(tag -> tag.length() <= 32)
                        .toList();
            } catch (RuntimeException ignored) {
                tags = List.of();
            }
        }
        return FavoriteItemVO.builder()
                .id(item.getId())
                .contentType(item.getContentType())
                .source(item.getSource())
                .contentKey(item.getContentKey())
                .title(item.getTitle())
                .coverUrl(item.getCoverUrl())
                .detailUrl(item.getDetailUrl())
                .tags(tags)
                .createTime(item.getCreateTime())
                .build();
    }

    @Override
    public boolean isFavorited(long userId, String contentType, String contentKey) {        if (StringUtils.isAnyBlank(contentType, contentKey)) {
            return false;
        }
        return this.exists(new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getUserId, userId)
                .eq(FavoriteItem::getContentType, contentType.trim())
                .eq(FavoriteItem::getContentKey, contentKey.trim()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean toggleFavorite(FavoriteAddRequest addRequest, long userId) {
        // 参数兜底校验（类型白名单复用 add 的同一套约束）
        ThrowUtils.throwIf(!ALLOWED_TYPES.contains(addRequest.getContentType()),
                ErrorCode.PARAMS_ERROR, "不支持收藏该类型内容");
        String contentKey = StrUtil.trimToEmpty(addRequest.getContentKey());
        ThrowUtils.throwIf(contentKey.isEmpty(), ErrorCode.PARAMS_ERROR, "内容标识不能为空");
        FavoriteItem existing = this.getBaseMapper().selectOneIncludeDelete(userId, addRequest.getContentType(), addRequest.getContentKey());
        if (existing != null) {
            if (existing.getIsDelete().equals(1)) {
                this.baseMapper.unDelete(existing.getId());
                List<String> normalizedTags = JsonUtils.toList(existing.getTags(), String.class);
                if (!normalizedTags.isEmpty()) {
                    tasteProfileService.recordFavoriteTags(userId, normalizedTags);
                }
                return true;
            } else {
                // 已收藏 → 取消（按主键删除，保留越权防护语义）
                this.removeById(existing.getId());
                return false;
            }

        }
        addFavorite(addRequest, userId);
        return true;
    }

    @Override
    public void fillFavoritedKeys(SearchVO vo, Long userId) {
        if (vo == null || userId == null) {
            return;
        }
        // 1. 从各结果列表提取 (类型, 内容键) 对（键提取规则与前端卡片 content-key 严格对齐）
        List<String[]> pairs = new ArrayList<>();
        collectPairs(vo.getWebList(), SearchTypeEnum.WEB.getValue(), pairs);
        collectPairs(vo.getPostList(), SearchTypeEnum.POST.getValue(), pairs);
        collectPairs(vo.getUserList(), SearchTypeEnum.USER.getValue(), pairs);
        collectPairs(vo.getPictureList(), SearchTypeEnum.PICTURE.getValue(), pairs);
        if (vo.getDataList() != null) {
            for (Object item : vo.getDataList()) {
                if (item instanceof GalleryItem galleryItem) {
                    String type = "gallery".equals(galleryItem.getKind())
                            ? SearchTypeEnum.ALBUM.getValue() : SearchTypeEnum.ILLUSTRATION.getValue();
                    collectPairs(List.of(item), type, pairs);
                } else if (item instanceof WorkItem workItem) {
                    collectPairs(List.of(item), workItem.getContentType(), pairs);
                }
            }
        }
        if (pairs.isEmpty()) {
            vo.setFavoritedKeys(List.of());
            return;
        }
        vo.setFavoritedKeys(queryExistingComposites(userId, pairs));
    }

    @Override
    public List<String> listExistingKeys(long userId,
                                         List<FavoriteExistsRequest.Item> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String[]> pairs = items.stream()
                .filter(item -> StrUtil.isNotBlank(item.getContentType()) && StrUtil.isNotBlank(item.getContentKey()))
                .map(item -> new String[]{item.getContentType().trim(), item.getContentKey().trim()})
                .toList();
        if (pairs.isEmpty()) {
            return List.of();
        }
        return queryExistingComposites(userId, pairs);
    }

    /**
     * 一次 SQL 查出已收藏的复合键（"类型:键"），按类型分组走 IN 查询
     */
    private List<String> queryExistingComposites(long userId, List<String[]> pairs) {
        Map<String, List<String>> byType = pairs.stream().collect(
                Collectors.groupingBy(pair -> pair[0],
                        Collectors.mapping(pair -> pair[1], Collectors.toList())));
        // 动态拼装 (type = ? and key in (...)) or (...) 单条查询
        LambdaQueryWrapper<FavoriteItem> wrapper = new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getUserId, userId)
                .and(outer -> {
                    for (Map.Entry<String, List<String>> entry : byType.entrySet()) {
                        outer.or(inner -> inner.eq(FavoriteItem::getContentType, entry.getKey())
                                .in(FavoriteItem::getContentKey, entry.getValue()));
                    }
                });
        return this.list(wrapper).stream()
                .map(item -> item.getContentType() + ":" + item.getContentKey())
                .toList();
    }

    /**
     * 提取单类结果列表的内容键对（键提取统一走 utils，避免 service 依赖 datasource 模型）
     */
    private void collectPairs(List<?> items, String type, List<String[]> pairs) {
        if (items == null) {
            return;
        }
        for (Object item : items) {
            String key = FavoriteKeyUtils.extract(item);
            if (StringUtils.isNotBlank(key)) {
                pairs.add(new String[]{type, key});
            }
        }
    }
}
