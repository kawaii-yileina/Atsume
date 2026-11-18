package com.elaina.search.quality.sanitize;
import com.elaina.search.quality.health.QualityStats;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.content.PostVO;

import org.springframework.stereotype.Component;

/**
 * 帖子结果清洗：按帖子 id 去重（ES 索引异常时可能出现重复文档）
 *
 * @author elaina
 */
@Component
public class PostResultSanitizer implements SearchResultSanitizer<PostVO> {

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.POST.getValue());
    }

    @Override
    public List<PostVO> sanitize(List<PostVO> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<PostVO> unique = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (PostVO item : items) {
            if (item.getId() == null) {
                continue;
            }
            if (!seen.add(item.getId())) {
                stats.incrementDuplicate();
                continue;
            }
            unique.add(item);
        }
        return unique;
    }
}
