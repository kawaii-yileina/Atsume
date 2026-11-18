package com.elaina.search.model.vo.follow;

import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Data;

/**
 * 关注/粉丝列表中的用户。
 *
 * @author elaina
 */
@Data
@Builder
public class FollowUserVO {

    private Long userId;

    private String userName;

    private String userAvatar;

    private String userProfile;

    private LocalDateTime followTime;

    /**
     * 当前查看者与这一行的关系：SELF / FOLLOWING / MUTUAL / FOLLOWER / NONE。
     */
    private String status;
}
