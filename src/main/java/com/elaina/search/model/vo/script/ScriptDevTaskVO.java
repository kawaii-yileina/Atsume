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

    /**
     * 失败后保留的续跑节点标识；为空表示下次重试从生成脚本开始
     */
    private String resumeNode;

    /**
     * 续跑节点的中文名，前端直接展示
     */
    private String resumeNodeText;

    /**
     * 续跑时复用的修订 id
     */
    private Long resumeRevisionId;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
