package com.elaina.search.model.vo.follow;

import lombok.Builder;
import lombok.Data;

/**
 * 用户关注统计。
 *
 * @author elaina
 */
@Data
@Builder
public class FollowStatsVO {

    private long followingCount;

    private long followerCount;
}
