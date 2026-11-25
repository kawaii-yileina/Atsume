package com.elaina.search.model.vo.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import lombok.Builder;
import lombok.Getter;

/**
 * 脚本修订版本视图（A4.1）：含各阶段状态与报告，供 owner/管理员审核
 *
 * @author elaina
 */
@Getter
@Builder(toBuilder = true)
public class ScriptRevisionVO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Long taskId;

    /**
     * 所属任务号（便于定位是哪个任务产出的修订）
     */
    private String taskNo;

    /**
     * 所属任务的目标站点
     */
    private String targetUrl;

    private String scriptName;

    /**
     * 脚本展示名（脚本元数据 displayName；缺失时回退脚本名）
     */
    private String displayName;

    private String kind;

    private Integer roundNo;

    private String status;

    /**
     * 脚本全文（详情/审核台 diff 用）
     */
    private String content;

    private String metaJson;

    private String staticStatus;

    private String staticReport;

    private String aiReviewStatus;

    private String aiReviewReport;

    private String testStatus;

    private String testReport;

    private String paginationStatus;

    private String paginationReport;

    private String qualityStatus;

    private String qualityReport;

    private LocalDateTime createTime;
}
