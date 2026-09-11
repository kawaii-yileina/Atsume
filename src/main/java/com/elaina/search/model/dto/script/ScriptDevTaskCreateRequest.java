package com.elaina.search.model.dto.script;

import java.io.Serializable;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/**
 * 发起脚本开发任务的请求（A4.1）
 *
 * @author elaina
 */
@Data
public class ScriptDevTaskCreateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 任务类型：NEW（新建源）/ FIX（修复源）；缺省 NEW
     */
    private String kind;

    /**
     * 目标站点地址（NEW 必填）
     */
    @NotBlank(message = "目标站点地址不能为空")
    @Size(max = 1024, message = "目标站点地址过长")
    private String targetUrl;

    /**
     * 用户需求描述（期望抓取的内容/筛选维度等）
     */
    @Size(max = 2000, message = "需求描述过长")
    private String requirement;

    /**
     * 目标可见性：PRIVATE（默认）/ PUBLIC（公开须管理员审核）
     */
    private String visibility;
}
