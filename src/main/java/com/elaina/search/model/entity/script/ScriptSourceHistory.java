package com.elaina.search.model.entity.script;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 脚本源码历史：每次内容变化前的快照，用于手动编辑后的回退。
 *
 * 只存内容本体和一句来源说明，不参与注册表寻址；source_id 指向 script_source。
 *
 * @author elaina
 */
@TableName(value = "script_source_history")
@Data
public class ScriptSourceHistory implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sourceId;

    /**
     * 冗余保存脚本名：源被删除后历史仍能看出属于哪份脚本
     */
    private String scriptName;

    private String content;

    /**
     * 这份快照是在什么动作前留下的，如“手动编辑前”“AI 启用前”“回退前”
     */
    private String note;

    private LocalDateTime createTime;
}
