package com.elaina.search.model.dto.llm;

import java.io.Serializable;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/**
 * 管理员更新 LLM 角色配置请求（A4.1）
 *
 * @author elaina
 */
@Data
public class LlmConfigUpdateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "base-url 不能为空")
    @Size(max = 512)
    private String baseUrl;

    @NotBlank(message = "模型名不能为空")
    @Size(max = 128)
    private String model;

    /**
     * API Key：留空表示保留原值（首次配置必填）
     */
    @Size(max = 512)
    private String apiKey;

    @DecimalMin(value = "0.0", message = "温度不能小于 0")
    @DecimalMax(value = "2.0", message = "温度不能大于 2")
    private double temperature = 0.2;

    @Min(value = 1, message = "max-tokens 不合法")
    @Max(value = 200_000, message = "max-tokens 过大")
    private int maxTokens = 4096;

    @Min(value = 1, message = "超时不合法")
    @Max(value = 600, message = "超时过大")
    private int timeoutSeconds = 120;

    private Boolean enabled = Boolean.TRUE;
}
