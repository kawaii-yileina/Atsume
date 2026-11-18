package com.elaina.search.mapper.follow;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.follow.UserFollow;
import org.apache.ibatis.annotations.Mapper;

/**
 * 关注关系 Mapper。
 *
 * @author elaina
 */
@Mapper
public interface UserFollowMapper extends BaseMapper<UserFollow> {
}
