package com.elaina.search.model.entity.ai;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * LLM 角色配置（A4.1）：数据库覆盖项，缺省回退配置文件
 *
 * @author elaina
 */
@TableName(value = "llm_config")
@Data
public class LlmConfigEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 角色：doctor/reviewer/quality
     */
    private String role;

    private String baseUrl;

    /**
     * API Key 密文（AES-GCM）
     */
    private String apiKeyCipher;

    private String model;

    private BigDecimal temperature;

    private Integer maxTokens;

    private Integer timeoutSeconds;

    private Boolean enabled;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
