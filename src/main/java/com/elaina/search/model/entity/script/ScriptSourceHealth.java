package com.elaina.search.model.entity.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 来源健康记录：脚本运行指标，和脚本内容/启停状态分开存。
 *
 * @author elaina
 */
@TableName("script_source_health")
@Data
public class ScriptSourceHealth implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 脚本名（全局唯一，和注册表寻址键一致）
     */
    @TableId(value = "script_name", type = IdType.INPUT)
    private String scriptName;

    private Integer searchFailureCount;

    private Integer detailFailureCount;

    private Integer playbackFailureCount;

    private LocalDateTime lastSuccessTime;

    /**
     * 最近一次搜索失败时间：冷却只按它计算，详情失败不延长搜索冷却
     */
    private LocalDateTime lastSearchFailureTime;

    private LocalDateTime lastFailureTime;

    /**
     * SEARCH / DETAIL / PLAYBACK
     */
    private String lastFailureStage;

    /**
     * ScriptFailureKind 名称
     */
    private String lastFailureKind;

    private String lastFailureReason;

    private LocalDateTime lastVerificationTime;

    private LocalDateTime updateTime;
}
