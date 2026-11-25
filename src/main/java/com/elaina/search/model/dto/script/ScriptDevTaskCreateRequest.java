package com.elaina.search.model.dto.script;

import java.io.Serializable;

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
     * 修复任务要修改的脚本名；本地不区分公开/私有，修复时按名称直接读取原脚本
     */
    @Size(max = 128, message = "脚本名过长")
    private String sourceScriptName;

    /**
     * 目标站点地址；新建源必填，修复任务可留空（按脚本名定位原脚本）。
     */
    @Size(max = 1024, message = "目标站点地址过长")
    private String targetUrl;

    /**
     * 用户需求描述（期望抓取的内容/筛选维度等）
     */
    @Size(max = 2000, message = "需求描述过长")
    private String requirement;
}
