package com.elaina.search.model.dto.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * 用户注册请求
 *
 * @author elaina
 */
@Data
public class UserRegisterRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "账号不能为空")
    @Size(min = 4, max = 32, message = "账号长度须在 4~32 位之间")
    private String userAccount;

    @NotBlank(message = "密码不能为空")
    @Size(min = 8, max = 32, message = "密码长度须在 8~32 位之间")
    private String userPassword;

    @NotBlank(message = "确认密码不能为空")
    private String checkPassword;
}
