package com.elaina.search.model.vo.script.timeline;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 时间线事件：一行可读文案 + 可选技术细节。
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptTimelineEventVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String eventType;

    private String eventTypeText;

    /**
     * RUNNING / PASS / FAIL / SKIPPED / INFO / SAFE / UNSAFE / LOW
     */
    private String status;

    private String summary;

    /**
     * 原始结构化细节，前端默认折叠，用户可主动展开
     */
    private String detailJson;

    private String model;

    /**
     * 本次模型调用的输入 + 输出 token 合计。
     */
    private Integer tokens;

    private Integer tokensInput;

    private Integer tokensOutput;

    private Integer tokensCacheRead;

    private Integer tokensCacheWrite;

    private Long durationMs;

    private LocalDateTime createTime;
}
