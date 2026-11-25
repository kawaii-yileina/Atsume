package com.elaina.search.model.entity.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 脚本修订内的单个工作流步骤结果。
 *
 * 每个修订内同一个 step_id 只保留一行：步骤重复执行时覆盖结果并递增 attempt_no，
 * 完整执行轨迹仍由 script_revision_event 记录。
 *
 * @author elaina
 */
@TableName(value = "script_revision_step")
@Data
public class ScriptRevisionStep implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long revisionId;

    /**
     * 稳定的步骤标识，例如 GENERATE / STATIC / AI_REVIEW
     */
    private String stepId;

    /**
     * 步骤展示名快照，避免以后改名后历史记录跟着变化
     */
    private String stepName;

    /**
     * RUNNING / PASS / SKIP / FAIL / ABORTED
     */
    private String status;

    private String summary;

    private String detailJson;

    private Long durationMs;

    /**
     * 同一修订内该步骤第几次执行
     */
    private Integer attemptNo;

    private Integer roundNo;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
