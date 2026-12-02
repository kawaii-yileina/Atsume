package com.elaina.search.model.vo.ai;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 模型调用列表项：只包含定位和成本信息，不返回请求与响应正文。
 *
 * 正文可能非常大，列表接口默认不携带；需要看内容时再按 ID 查询详情。
 *
 * @author elaina
 */
@Getter
@Builder
public class LlmCallLogVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String scopeType;

    private Long taskId;

    private Long revisionId;

    private Integer roundNo;

    private String stepId;

    private String sessionKey;

    private String role;

    private String model;

    private String status;

    private String finishReason;

    private String errorType;

    private String errorMessage;

    private Integer tokensInput;

    private Integer tokensOutput;

    private Integer tokensTotal;

    private Integer tokensCacheRead;

    private Integer tokensCacheWrite;

    private Long durationMs;

    private Integer requestChars;

    private Integer responseChars;

    private LocalDateTime requestTime;

    private LocalDateTime completeTime;
}
