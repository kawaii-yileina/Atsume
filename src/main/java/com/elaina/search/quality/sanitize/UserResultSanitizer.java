package com.elaina.search.quality.sanitize;
import com.elaina.search.quality.health.QualityStats;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.user.UserVO;

import org.springframework.stereotype.Component;

/**
 * 用户结果清洗：按用户 id 去重
 *
 * @author elaina
 */
@Component
public class UserResultSanitizer implements SearchResultSanitizer<UserVO> {

    @Override
    public List<String> getTypes() {
        return List.of(SearchTypeEnum.USER.getValue());
    }

    @Override
    public List<UserVO> sanitize(List<UserVO> items, QualityStats stats) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        List<UserVO> unique = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (UserVO item : items) {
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
