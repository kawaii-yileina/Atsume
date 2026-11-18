package com.elaina.search.quality.sanitize;
import com.elaina.search.quality.health.QualityStats;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.text.UrlNormalizer;

import org.springframework.stereotype.Component;

/**
 * 插画/图集结果清洗：按详情地址去重
 *
 * 多个脚本源可能收录同一作品，按详情页地址归一后只保留先出现的一条。
 *
 * @author elaina
 */
@Component
public class GalleryResultSanitizer implements SearchResultSanitizer<GalleryItem> {

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.ILLUSTRATION.getValue(), SearchTypeEnum.ALBUM.getValue());
    }

    @Override
    public List<GalleryItem> sanitize(List<GalleryItem> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<GalleryItem> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (GalleryItem item : items) {
            normalizeUrls(item);
            String key = detailKey(item);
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
        return unique;
    }

    /**
     * 逐个字段校验地址：非 http/https 的字段清空，避免前端把 javascript:/data: 当链接使用
     */
    private void normalizeUrls(GalleryItem item) {
        item.setUrl(safeUrl(item.getUrl()));
        item.setThumbUrl(safeUrl(item.getThumbUrl()));
        item.setSourceUrl(safeUrl(item.getSourceUrl()));
        item.setGalleryUrl(safeUrl(item.getGalleryUrl()));
    }

    private String safeUrl(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return UrlNormalizer.isHttpUrl(value) ? value : null;
    }

    /**
     * 详情地址优先，缺失时退回图片地址；两者都无效视为无效条目
     */
    private String detailKey(GalleryItem item) {
        String key = UrlNormalizer.normalize(item.getSourceUrl());
        if (!key.isEmpty()) {
            return key;
        }
        key = UrlNormalizer.normalize(item.getGalleryUrl());
        if (!key.isEmpty()) {
            return key;
        }
        return UrlNormalizer.normalize(item.getUrl());
    }
}
