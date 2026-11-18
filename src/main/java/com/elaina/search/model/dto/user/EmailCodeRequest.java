package com.elaina.search.model.dto.user;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * 发送邮箱验证码请求。
 *
 * @author elaina
 */
@Data
public class EmailCodeRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "邮箱不能为空")
    @Email(message = "邮箱格式不正确")
    @Size(max = 128, message = "邮箱过长")
    private String email;

    /**
     * REGISTER / LOGIN
     */
    @NotBlank(message = "验证码用途不能为空")
    private String purpose;
}
