package com.elaina.search.model.dto.user;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * 用户信息更新请求（新增/修改共用）
 *
 * @author elaina
 */
@Data
public class UserUpdateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @Min(value = 1, message = "用户 id 不合法")
    private Long id;

    @Size(max = 64, message = "昵称最长 64 字")
    private String userName;

    @Size(max = 1024, message = "头像地址过长")
    private String userAvatar;

    @Size(max = 512, message = "简介最长 512 字")
    private String userProfile;

    /**
     * 仅管理员可用
     */
    private String userRole;
}
