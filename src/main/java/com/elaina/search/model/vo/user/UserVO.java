package com.elaina.search.model.vo.user;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 用户展示 VO（对外接口统一出参，脱敏）
 *
 * @author elaina
 */
@Getter
@Builder
public class UserVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String userName;

    private String userAvatar;

    private String userProfile;

    private String userRole;

    private LocalDateTime createTime;
}
