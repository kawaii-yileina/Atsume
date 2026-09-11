package com.elaina.search.model.entity;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 用户数据源凭据（A4.1 §9.8）：AES-GCM 加密存储，永不进模型上下文
 * <p>按 host 匹配注入；图片代理使用"看图人自己"的凭据，而非脚本所有者。</p>
 *
 * @author elaina
 */
@TableName(value = "user_source_credential")
@Data
public class UserSourceCredential implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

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
