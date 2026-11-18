package com.elaina.search.service.follow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.mapper.follow.UserFollowMapper;
import com.elaina.search.model.entity.follow.UserFollow;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.vo.follow.FollowStatsVO;
import com.elaina.search.model.vo.follow.FollowStatusVO;
import com.elaina.search.model.vo.follow.FollowUserVO;
import com.elaina.search.service.user.UserService;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 关注关系：关注、取关、关注/粉丝分页列表、统计和批量状态。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class FollowService {

    private final UserFollowMapper followMapper;

    private final UserService userService;

    private final RateLimiterManager rateLimiterManager;

    public FollowStatsVO stats(long userId) {
        long followingCount = followMapper.selectCount(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getFollowerId, userId));
        long followerCount = followMapper.selectCount(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getFollowingId, userId));
        return FollowStatsVO.builder()
                .followingCount(followingCount)
                .followerCount(followerCount)
                .build();
    }

    public IPage<FollowUserVO> listFollowing(long ownerId, long viewerId, int page, int pageSize) {
        return listRelationPage(true, ownerId, viewerId, page, pageSize);
    }

    public IPage<FollowUserVO> listFollowers(long ownerId, long viewerId, int page, int pageSize) {
        return listRelationPage(false, ownerId, viewerId, page, pageSize);
    }

    public FollowStatusVO status(long userId, long targetId) {
        return FollowStatusVO.builder().status(statusOf(userId, targetId)).build();
    }

    public Map<Long, String> batchStatus(long viewerId, List<Long> userIds) {
        ThrowUtils.throwIf(userIds == null, ErrorCode.PARAMS_ERROR, "用户列表不能为空");
        List<Long> targets = userIds.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .limit(100)
                .toList();
        Map<Long, String> result = new LinkedHashMap<>();
        Map<Long, String> statuses = statusMap(viewerId, targets);
        for (Long id : targets) {
            result.put(id, statuses.getOrDefault(id, "NONE"));
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void follow(long userId, long targetId) {
        ThrowUtils.throwIf(userId == targetId, ErrorCode.PARAMS_ERROR, "不能关注自己");
        ThrowUtils.throwIf(userService.getById(targetId) == null,
                ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        rateLimiterManager.checkRate(String.valueOf(userId), "follow-user", 0.5);
        ThrowUtils.throwIf(exists(userId, targetId),
                ErrorCode.OPERATION_ERROR, "已经关注过了");

        UserFollow relation = new UserFollow();
        relation.setFollowerId(userId);
        relation.setFollowingId(targetId);
        ThrowUtils.throwIf(followMapper.insert(relation) <= 0,
                ErrorCode.SYSTEM_ERROR, "关注失败");
    }

    @Transactional(rollbackFor = Exception.class)
    public void unfollow(long userId, long targetId) {
        ThrowUtils.throwIf(followMapper.delete(new LambdaQueryWrapper<UserFollow>()
                        .eq(UserFollow::getFollowerId, userId)
                        .eq(UserFollow::getFollowingId, targetId)) <= 0,
                ErrorCode.OPERATION_ERROR, "尚未关注该用户");
    }

    private IPage<FollowUserVO> listRelationPage(boolean following,
                                                 long ownerId, long viewerId,
                                                 int page, int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        LambdaQueryWrapper<UserFollow> wrapper = new LambdaQueryWrapper<UserFollow>()
                .eq(following ? UserFollow::getFollowerId : UserFollow::getFollowingId, ownerId)
                .orderByDesc(UserFollow::getCreateTime)
                .orderByDesc(UserFollow::getId);
        long total = followMapper.selectCount(wrapper);
        long offset = (long) (safePage - 1) * safeSize;
        List<UserFollow> relations = followMapper.selectList(wrapper
                .last("LIMIT " + safeSize + " OFFSET " + offset));

        List<Long> targetIds = relations.stream()
                .map(item -> following ? item.getFollowingId() : item.getFollowerId())
                .toList();
        Map<Long, User> users = new HashMap<>();
        if (!targetIds.isEmpty()) {
            for (User user : userService.listByIds(targetIds)) {
                users.put(user.getId(), user);
            }
        }
        Map<Long, String> statuses = statusMap(viewerId, targetIds);
        List<FollowUserVO> records = new ArrayList<>(relations.size());
        for (UserFollow relation : relations) {
            long targetId = following ? relation.getFollowingId() : relation.getFollowerId();
            User user = users.get(targetId);
            if (user == null) {
                continue;
            }
            records.add(FollowUserVO.builder()
                    .userId(targetId)
                    .userName(user.getUserName())
                    .userAvatar(user.getUserAvatar())
                    .userProfile(user.getUserProfile())
                    .followTime(relation.getCreateTime())
                    .status(statuses.getOrDefault(targetId, "NONE"))
                    .build());
        }

        Page<FollowUserVO> result = new Page<>(safePage, safeSize);
        result.setTotal(total);
        result.setRecords(records);
        return result;
    }

    private Map<Long, String> statusMap(long viewerId, List<Long> targetIds) {
        Map<Long, String> result = new HashMap<>();
        if (targetIds == null || targetIds.isEmpty()) {
            return result;
        }
        Map<Long, String> defaults = new HashMap<>();
        for (Long targetId : targetIds) {
            defaults.put(targetId, targetId == viewerId ? "SELF" : "NONE");
        }
        if (viewerId <= 0) {
            return defaults;
        }

        Set<Long> following = new HashSet<>();
        List<UserFollow> outgoing = followMapper.selectList(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getFollowerId, viewerId)
                .in(UserFollow::getFollowingId, targetIds));
        for (UserFollow relation : outgoing) {
            following.add(relation.getFollowingId());
        }

        Set<Long> followers = new HashSet<>();
        List<UserFollow> incoming = followMapper.selectList(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getFollowingId, viewerId)
                .in(UserFollow::getFollowerId, targetIds));
        for (UserFollow relation : incoming) {
            followers.add(relation.getFollowerId());
        }

        for (Long targetId : targetIds) {
            if (targetId == viewerId) {
                result.put(targetId, "SELF");
            } else if (following.contains(targetId) && followers.contains(targetId)) {
                result.put(targetId, "MUTUAL");
            } else if (following.contains(targetId)) {
                result.put(targetId, "FOLLOWING");
            } else if (followers.contains(targetId)) {
                result.put(targetId, "FOLLOWER");
            } else {
                result.put(targetId, "NONE");
            }
        }
        return result;
    }

    private String statusOf(long viewerId, long targetId) {
        if (viewerId == targetId) {
            return "SELF";
        }
        boolean following = exists(viewerId, targetId);
        boolean followedBy = exists(targetId, viewerId);
        if (following && followedBy) {
            return "MUTUAL";
        }
        if (following) {
            return "FOLLOWING";
        }
        if (followedBy) {
            return "FOLLOWER";
        }
        return "NONE";
    }

    private boolean exists(long followerId, long followingId) {
        return followMapper.selectCount(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getFollowerId, followerId)
                .eq(UserFollow::getFollowingId, followingId)) > 0;
    }
}
