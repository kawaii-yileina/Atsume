package com.elaina.search.model.entity.ai;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 模型调用审计记录：一次模型调用一行。
 *
 * 请求消息与响应正文完整保存，用于还原模型当时看到的内容和给出的结果；
 * 密钥、Cookie 等敏感字段在写入前统一脱敏，正文本身不做长度截断。
 *
 * @author elaina
 */
@TableName(value = "llm_call_log")
@Data
public class LlmCallLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 调用来源，见 LlmCallScopeType
     */
    private String scopeType;

    private Long taskId;

    private Long revisionId;

    private Integer roundNo;

    private String stepId;

    private String sessionKey;

    /**
     * 模型角色，见 LlmRole
     */
    private String role;

    private String model;

    /**
     * 调用终态，见 LlmCallStatusEnum
     */
    private String status;

    /**
     * 完整请求快照：模型参数、消息列表和工具声明
     */
    private String requestJson;

    private Integer requestChars;

    private String responseText;

    private Integer responseChars;

    /**
     * 推理模型返回的思考内容；非推理模型为空
     */
    private String responseThinking;

    /**
     * 响应中的工具调用参数
     */
    private String toolCallsJson;

    private String finishReason;

    private String errorType;

    private String errorMessage;

    private Integer tokensInput;

    private Integer tokensOutput;

    private Integer tokensTotal;

    private Integer tokensCacheRead;

    private Integer tokensCacheWrite;

    private Long durationMs;

    /**
     * 发起调用的时间
     */
    private LocalDateTime requestTime;

    private LocalDateTime completeTime;
}
