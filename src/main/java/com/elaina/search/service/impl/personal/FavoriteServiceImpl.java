package com.elaina.search.service.impl.personal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
import com.elaina.search.model.dto.favorite.FavoriteStatusRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.enums.personal.ContentCategoryEnum;
import com.elaina.search.model.enums.personal.FavoriteStatusEnum;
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
 * 并发方案：内容联合唯一索引 + DuplicateKeyException 幂等兜底。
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
    public long addFavorite(FavoriteAddRequest addRequest) {
        return upsertFavorite(addRequest,
                FavoriteStatusEnum.resolve(addRequest.getStatus()), false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long collectFavorite(FavoriteAddRequest addRequest, String status) {
        return upsertFavorite(addRequest, FavoriteStatusEnum.resolve(status), true);
    }

    /**
     * 收藏落库：先按唯一键查一次，已存在就按需更新状态与来源信息。
     *
     * 不做“删除再插入”，因为收藏记录 id 可能被「我的」页或观看进度引用；
     * 保留 id 可以让状态切换不打断这些关联。
     */
    private long upsertFavorite(FavoriteAddRequest addRequest,
                                String status, boolean overwriteStatus) {
        // 1. 类型白名单 + tag 归一脱敏（异站 tag 统一为小写去重词表）
        ThrowUtils.throwIf(!ALLOWED_TYPES.contains(addRequest.getContentType()),
                ErrorCode.PARAMS_ERROR, "不支持收藏该类型内容");
        List<String> normalizedTags = sensitiveWordManager.desensitizeAll(
                        addRequest.getTags() == null ? List.of() : addRequest.getTags())
                .stream()
                .map(tag -> StringUtils.trimToEmpty(tag).toLowerCase())
                .filter(StringUtils::isNotEmpty)
                .distinct()
                .limit(10)
                .toList();
        String contentKey = StringUtils.trimToEmpty(addRequest.getContentKey());
        FavoriteItem existing = this.getBaseMapper().selectOneIncludeDelete(
                addRequest.getContentType(), contentKey);
        if (existing != null) {
            boolean deleted = existing.getIsDelete() != null && existing.getIsDelete() == 1;
            if (deleted) {
                // 逻辑删除的记录仍占用唯一索引，必须恢复后再改状态。
                this.baseMapper.unDelete(existing.getId());
            }
            if (deleted || overwriteStatus) {
                this.lambdaUpdate()
                        .eq(FavoriteItem::getId, existing.getId())
                        .set(FavoriteItem::getStatus, status)
                        .update();
            }
            if (deleted || overwriteStatus) {
                this.lambdaUpdate()
                        .eq(FavoriteItem::getId, existing.getId())
                        .set(StringUtils.isNotBlank(addRequest.getSource()),
                                FavoriteItem::getSource, StringUtils.trimToEmpty(addRequest.getSource()))
                        .set(StringUtils.isNotBlank(addRequest.getTitle()),
                                FavoriteItem::getTitle, StringUtils.trim(addRequest.getTitle()))
                        .set(StringUtils.isNotBlank(addRequest.getCoverUrl()),
                                FavoriteItem::getCoverUrl, addRequest.getCoverUrl())
                        .set(StringUtils.isNotBlank(addRequest.getDetailUrl()),
                                FavoriteItem::getDetailUrl, addRequest.getDetailUrl())
                        .set(!normalizedTags.isEmpty(),
                                FavoriteItem::getTags, SearchTypeEnum.toJsonTags(normalizedTags))
                        .update();
            }
            recordFavoriteTaste(normalizedTags);
            return existing.getId();
        }

        FavoriteItem item = new FavoriteItem();
        item.setContentType(addRequest.getContentType());
        item.setSource(StringUtils.trimToEmpty(addRequest.getSource()));
        item.setContentKey(contentKey);
        item.setTitle(StringUtils.trim(addRequest.getTitle()));
        item.setCoverUrl(addRequest.getCoverUrl());
        item.setDetailUrl(addRequest.getDetailUrl());
        item.setStatus(status);
        item.setTags(SearchTypeEnum.toJsonTags(normalizedTags));
        try {
            this.save(item);
            recordFavoriteTaste(normalizedTags);
            return item.getId();
        } catch (DuplicateKeyException e) {
            // 并发同时收藏时唯一索引兜底：回到已有记录，必要时补状态。
            FavoriteItem concurrent = this.getOne(new LambdaQueryWrapper<FavoriteItem>()
                    .eq(FavoriteItem::getContentType, addRequest.getContentType())
                    .eq(FavoriteItem::getContentKey, contentKey));
            log.info("duplicate favorite ignored, type={}, key={}",
                    addRequest.getContentType(), StringUtils.abbreviate(contentKey, 64));
            if (concurrent == null) {
                return 0L;
            }
            if (overwriteStatus) {
                this.lambdaUpdate()
                        .eq(FavoriteItem::getId, concurrent.getId())
                        .set(FavoriteItem::getStatus, status)
                        .update();
            }
            return concurrent.getId();
        }
    }

    /**
     * 收藏标签是强偏好信号；画像沉淀失败不能影响收藏本身。
     */
    private void recordFavoriteTaste(List<String> normalizedTags) {
        if (!normalizedTags.isEmpty()) {
            tasteProfileService.recordFavoriteTags(normalizedTags);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateStatus(FavoriteStatusRequest request) {
        FavoriteStatusEnum status = FavoriteStatusEnum.getEnumByValue(request.getStatus());
        ThrowUtils.throwIf(status == null, ErrorCode.PARAMS_ERROR,
                "收藏状态只能是想看、在看或看过");
        FavoriteItem item = this.getOne(new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getContentType, request.getContentType().trim())
                .eq(FavoriteItem::getContentKey, request.getContentKey().trim()));
        ThrowUtils.throwIf(item == null, ErrorCode.NOT_FOUND_ERROR, "收藏记录不存在");
        item.setStatus(status.getValue());
        return this.updateById(item);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeFavoriteByKey(String contentType, String contentKey) {
        if (StringUtils.isAnyBlank(contentType, contentKey)) {
            return false;
        }
        return this.remove(new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getContentType, contentType.trim())
                .eq(FavoriteItem::getContentKey, contentKey.trim()));
    }

    @Override
    public FavoriteItemVO findFavorite(String contentType, String contentKey) {
        if (StringUtils.isAnyBlank(contentType, contentKey)) {
            return null;
        }
        FavoriteItem item = this.getOne(new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getContentType, contentType.trim())
                .eq(FavoriteItem::getContentKey, contentKey.trim()));
        return toVo(item);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeFavorite(long id) {
        FavoriteItem item = this.getById(id);
        ThrowUtils.throwIf(item == null, ErrorCode.NOT_FOUND_ERROR);
        return this.removeById(id);
    }

    @Override
    public IPage<FavoriteItem> listMyFavorites(String contentType, String status,
                                               long current, long pageSize) {
        return listMyFavorites(contentType, status, null, current, pageSize);
    }

    @Override
    public IPage<FavoriteItem> listMyFavorites(String contentType, String status,
                                               String category, long current, long pageSize) {
        LambdaQueryWrapper<FavoriteItem> queryWrapper = new LambdaQueryWrapper<FavoriteItem>()
                .orderByDesc(FavoriteItem::getCreateTime);
        if (StringUtils.isNotBlank(contentType)) {
            queryWrapper.eq(FavoriteItem::getContentType, contentType);
        }
        ContentCategoryEnum parsedCategory = ContentCategoryEnum.parse(category);
        if (parsedCategory != null) {
            parsedCategory.applyTo(queryWrapper, FavoriteItem::getContentType);
        }
        if (StringUtils.isNotBlank(status)) {
            queryWrapper.eq(FavoriteItem::getStatus, FavoriteStatusEnum.resolve(status));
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
        if (StringUtils.isNotBlank(item.getTags())) {
            try {
                tags = JsonUtils.toList(item.getTags(), String.class).stream()
                        .filter(StringUtils::isNotBlank)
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
                .status(FavoriteStatusEnum.resolve(item.getStatus()))
                .tags(tags)
                .createTime(item.getCreateTime())
                .build();
    }

    @Override
    public boolean isFavorited(String contentType, String contentKey) {
        if (StringUtils.isAnyBlank(contentType, contentKey)) {
            return false;
        }
        return this.exists(new LambdaQueryWrapper<FavoriteItem>()
                .eq(FavoriteItem::getContentType, contentType.trim())
                .eq(FavoriteItem::getContentKey, contentKey.trim()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean toggleFavorite(FavoriteAddRequest addRequest) {
        // 参数兜底校验（类型白名单复用 add 的同一套约束）
        ThrowUtils.throwIf(!ALLOWED_TYPES.contains(addRequest.getContentType()),
                ErrorCode.PARAMS_ERROR, "不支持收藏该类型内容");
        String contentKey = StringUtils.trimToEmpty(addRequest.getContentKey());
        ThrowUtils.throwIf(contentKey.isEmpty(), ErrorCode.PARAMS_ERROR, "内容标识不能为空");
        FavoriteItem existing = this.getBaseMapper().selectOneIncludeDelete(addRequest.getContentType(), addRequest.getContentKey());
        if (existing != null) {
            if (existing.getIsDelete().equals(1)) {
                this.baseMapper.unDelete(existing.getId());
                List<String> normalizedTags = JsonUtils.toList(existing.getTags(), String.class);
                if (!normalizedTags.isEmpty()) {
                    tasteProfileService.recordFavoriteTags(normalizedTags);
                }
                return true;
            } else {
                // 已收藏 → 取消
                this.removeById(existing.getId());
                return false;
            }

        }
        addFavorite(addRequest);
        return true;
    }

    @Override
    public void fillFavoritedKeys(SearchVO vo) {
        if (vo == null) {
            return;
        }
        // 1. 从各结果列表提取 (类型, 内容键) 对（键提取规则与前端卡片 content-key 严格对齐）
        List<String[]> pairs = new ArrayList<>();
        collectPairs(vo.getWebList(), SearchTypeEnum.WEB.getValue(), pairs);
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
        vo.setFavoritedKeys(queryExistingComposites(pairs));
    }

    @Override
    public List<String> listExistingKeys(
                                         List<FavoriteExistsRequest.Item> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<String[]> pairs = items.stream()
                .filter(item -> StringUtils.isNotBlank(item.getContentType()) && StringUtils.isNotBlank(item.getContentKey()))
                .map(item -> new String[]{item.getContentType().trim(), item.getContentKey().trim()})
                .toList();
        if (pairs.isEmpty()) {
            return List.of();
        }
        return queryExistingComposites(pairs);
    }

    /**
     * 一次 SQL 查出已收藏的复合键（"类型:键"），按类型分组走 IN 查询
     */
    private List<String> queryExistingComposites(List<String[]> pairs) {
        Map<String, List<String>> byType = pairs.stream().collect(
                Collectors.groupingBy(pair -> pair[0],
                        Collectors.mapping(pair -> pair[1], Collectors.toList())));
        // 动态拼装 (type = ? and key in (...)) or (...) 单条查询
        LambdaQueryWrapper<FavoriteItem> wrapper = new LambdaQueryWrapper<FavoriteItem>()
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
