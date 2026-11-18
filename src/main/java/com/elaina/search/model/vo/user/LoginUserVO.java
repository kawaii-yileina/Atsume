package com.elaina.search.model.vo.user;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 登录用户 VO（写入 Session 的脱敏视图，不含密码）
 *
 * @author elaina
 */
@Getter
@Builder
public class LoginUserVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String userAccount;

    private String email;

    private String userName;

    private String userAvatar;

    private String userProfile;

    private String userRole;

    private LocalDateTime createTime;
}
