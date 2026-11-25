package com.elaina.search.model.vo.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本开发任务视图（A4.1）
 *
 * @author elaina
 */
@Getter
@Builder
public class ScriptDevTaskVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String taskNo;

    private String kind;

    private String targetUrl;

    /**
     * 修复任务对应的原脚本名，前端据此定位要修哪一份脚本
     */
    private String sourceScriptName;

    private String status;

    private String stage;

    private Integer roundNo;

    private String errorMessage;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
