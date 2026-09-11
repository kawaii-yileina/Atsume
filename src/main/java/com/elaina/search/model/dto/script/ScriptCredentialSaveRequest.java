package com.elaina.search.model.dto.script;

import java.io.Serializable;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/**
 * 保存用户数据源凭据请求（A4.1 §9.8）：明文入参，服务端加密落库
 *
 * @author elaina
 */
@Data
public class ScriptCredentialSaveRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 目标主机（如 www.pixiv.net）
     */
    @NotBlank(message = "host 不能为空")
    @Size(max = 128)
    private String host;

    /**
     * 关联脚本名（可选）
     */
    @Size(max = 64)
    private String scriptName;

    /**
     * 凭据明文（如 Cookie），仅用于本次加密，不回传
     */
    @NotBlank(message = "凭据不能为空")
    @Size(max = 4096)
    private String credential;
}
