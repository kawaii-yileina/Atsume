package com.elaina.search.model.entity.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 脚本开发任务（A4.1）：一次 AI 开发/修复数据源脚本的异步任务
 *
 * @author elaina
 */
@TableName(value = "script_dev_task")
@Data
public class ScriptDevTask implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 唯一对外任务号（用户/AI 轮询进度用）
     */
    private String taskNo;

    /**
     * 任务类型：NEW / FIX
     */
    private String kind;

    /**
     * 目标站点地址（NEW 必填；FIX 为待修复源地址）
     */
    private String targetUrl;

    /**
     * 修复任务对应的原脚本名；本地版按名称直接读取原脚本，不再区分归属可见性
     */
    private String sourceScriptName;

    /**
     * 用户需求描述
     */
    private String requirement;

    /**
     * QUEUED / RUNNING / SUCCEEDED / FAILED / CANCELED
     */
    private String status;

    /**
     * 当前阶段（状态机节点）
     */
    private String stage;

    /**
     * 当前轮次（上限 3）
     */
    private Integer roundNo;

    private String errorMessage;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
