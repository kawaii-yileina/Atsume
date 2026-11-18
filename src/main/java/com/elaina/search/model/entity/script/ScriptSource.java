package com.elaina.search.model.entity.script;
import com.elaina.search.model.enums.SearchTypeEnum;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 生效脚本源（A4.1）：注册表的事实来源
 * 内置源 owner_user_id 为 NULL 且 visibility=PUBLIC；AI 开发的源默认 PRIVATE。
 * 脚本全文存 content（AI 只写 DB，不碰文件/classpath，保证影响面可控）。
 *
 * @author elaina
 */
@TableName(value = "script_source")
@Data
public class ScriptSource implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 脚本名（全局唯一，注册表寻址键）
     */
    private String scriptName;

    /**
     * 数据类型（SearchTypeEnum.value）
     */
    private String searchType;

    private String displayName;

    private String description;

    private String sourceUrl;

    /**
     * 归属用户；内置源为 NULL
     */
    private Long ownerUserId;

    /**
     * PRIVATE / PUBLIC
     */
    private String visibility;

    /**
     * ACTIVE / DISABLED
     */
    private String status;

    /**
     * 当前生效的修订版本 id（内置源为 NULL）
     */
    private Long activeRevisionId;

    /**
     * 脚本全文（注册表装载源）
     */
    private String content;

    private Boolean requiresAuth;

    /**
     * 出网域名白名单 JSON 数组
     */
    private String allowedHosts;

    /**
     * 统一筛选声明 JSON
     */
    private String filters;

    private Integer failureCount;

    private LocalDateTime lastReloadTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
