package com.elaina.search.model.entity.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 站点登录凭据：AES-GCM 加密存储，永不进模型上下文。
 * 桌面版单用户，按 host 唯一匹配；图片代理直接使用这份本机凭据。
 *
 * @author elaina
 */
@TableName(value = "source_credential")
@Data
public class SourceCredential implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 目标主机（按 host 匹配）
     */
    private String host;

    /**
     * 关联脚本名（可空）
     */
    private String scriptName;

    /**
     * AES-GCM 密文
     */
    private String credentialCipher;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
