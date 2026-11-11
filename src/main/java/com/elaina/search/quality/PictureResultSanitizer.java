package com.elaina.search.quality;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.model.entity.Picture;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.UrlNormalizer;

import org.springframework.stereotype.Component;

/**
 * 图片结果清洗：按图片地址去重，丢弃非 http/https 的无效地址
 *
 * @author elaina
 */
@Component
public class PictureResultSanitizer implements SearchResultSanitizer<Picture> {

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.PICTURE.getValue());
    }

    @Override
    public List<Picture> sanitize(List<Picture> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<Picture> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Picture item : items) {
            String key = UrlNormalizer.normalize(item.getUrl());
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
}
