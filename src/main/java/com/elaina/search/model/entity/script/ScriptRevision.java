package com.elaina.search.model.entity.script;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 脚本修订版本（A4.1）：每轮尝试一行，append-only 可审计
 * 各阶段报告以 JSON 落库（static_json/ai_review_json/test_json/quality_json），
 * 供 AI 下一轮修订引用具体错误，也供审核台展示。
 *
 * @author elaina
 */
@TableName(value = "script_revision")
@Data
public class ScriptRevision implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long taskId;

    private String scriptName;

    /**
     * NEW / FIX
     */
    private String kind;

    /**
     * 脚本全文
     */
    private String content;

    /**
     * 解析出的元数据 JSON
     */
    private String metaJson;

    private Integer roundNo;

    /**
     * 静态扫描：PASS / FAIL
     */
    private String staticStatus;

    private String staticJson;

    /**
     * AI 安全审核：SAFE / UNSAFE
     */
    private String aiReviewStatus;

    private String aiReviewJson;

    /**
     * 沙箱实测：PASS / FAIL
     */
    private String testStatus;

    private String testJson;

    /**
     * 分页验收：PASS / FAIL / SKIPPED
     */
    private String paginationStatus;

    private String paginationJson;

    /**
     * 质量校验：PASS / LOW
     */
    private String qualityStatus;

    private String qualityJson;

    /**
     * 见 ScriptRevisionStatusEnum
     */
    private String status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
