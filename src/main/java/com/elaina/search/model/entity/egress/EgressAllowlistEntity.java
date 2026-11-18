package com.elaina.search.model.entity.egress;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 管理员可实时维护的出网白名单。
 *
 * @author elaina
 */
@TableName("egress_allowlist")
@Data
public class EgressAllowlistEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.INPUT)
    private Long id;

    private String hosts;

    private LocalDateTime updateTime;
}
