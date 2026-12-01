package com.elaina.search.model.vo.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本修订审计事件视图（A4.1）
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptRevisionEventVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Integer roundNo;

    private String eventType;

    private String actor;

    private String status;

    private String summary;

    private String model;

    private Integer tokens;

    private Integer tokensInput;

    private Integer tokensOutput;

    private Integer tokensCacheRead;

    private Integer tokensCacheWrite;

    private Long durationMs;

    private LocalDateTime createTime;
}
