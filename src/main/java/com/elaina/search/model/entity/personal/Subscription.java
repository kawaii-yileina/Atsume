package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 订阅实体：关键词 + 数据源的更新流（创新特性②）
 * 删除采用硬删除（唯一索引复用），订阅不需要回收站语义。
 *
 * @author elaina
 */
@TableName(value = "subscription")
@Data
public class Subscription implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * 数据源类型（album/illustration/picture/web）
     */
    private String searchType;

    /**
     * 订阅关键词（已脱敏）
     */
    private String keyword;

    /**
     * 未读新增条数（红点数据源，用户查看后清零）
     */
    private Integer newCount;

    /**
     * 最近一页条目键快照（JSON 数组，diff 基准）
     */
    private String lastSeenKeys;

    /**
     * 最近一次检查时间（到期判定依据）
     */
    private LocalDateTime lastSyncTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
