package com.elaina.search.model.vo.follow;

import lombok.Builder;
import lombok.Data;

/**
 * 当前用户与目标用户的关注状态。
 *
 * @author elaina
 */
@Data
@Builder
public class FollowStatusVO {

    private String status;
}
