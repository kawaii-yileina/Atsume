package com.elaina.search.model.vo.ai;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 模型调用详情：在列表信息之外返回完整请求快照、响应正文、思考内容和工具调用。
 *
 * @author elaina
 */
@Getter
@Builder
public class LlmCallLogDetailVO implements Serializable {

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

    /**
     * 完整请求快照，JSON 文本
     */
    private String requestJson;

    private String responseText;

    private String responseThinking;

    /**
     * 响应中的工具调用，JSON 数组文本
     */
    private String toolCallsJson;
}
