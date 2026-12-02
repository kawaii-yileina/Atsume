package com.elaina.search.model.entity.script;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 脚本修订审计事件（A4.1 §9.3 L8）：每步一行，含模型/耗时/token/报告
 *
 * @author elaina
 */
@TableName(value = "script_revision_event")
@Data
public class ScriptRevisionEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long revisionId;

    private Integer roundNo;

    /**
     * 见 ScriptRevisionEventTypeEnum
     */
    private String eventType;

    /**
     * 操作者：SYSTEM / ADMIN:{id} / OWNER:{id}
     */
    private String actor;

    private String status;

    private String summary;

    private String detailJson;

    private String model;

    /**
     * 输入 + 输出 token 合计，兼容旧数据；新数据同时写入下面的分项字段。
     */
    private Integer tokens;

    private Integer tokensInput;

    private Integer tokensOutput;

    private Integer tokensCacheRead;

    private Integer tokensCacheWrite;

    private Long durationMs;

    private LocalDateTime createTime;
}
