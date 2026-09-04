package com.elaina.search.model.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * 管理员新增用户请求
 *
 * @author elaina
 */
@Data
public class UserAddRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "账号不能为空")
    @Size(min = 4, max = 32, message = "账号长度须在 4~32 位之间")
    private String userAccount;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度须在 8~32 位之间")
    private String userPassword;

    @Size(max = 64, message = "昵称最长 64 字")
    private String userName;

    @NotBlank(message = "角色不能为空")
    private String userRole;
}
