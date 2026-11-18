package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 用户搜索历史（需求 R10）
 *
 * 同一用户同一关键词只保留一条，重复搜索刷新 updateTime；
 * 热词与相关搜索由本表聚合，不另设统计表。
 *
 * @author elaina
 */
@TableName(value = "search_history")
@Data
public class SearchHistory implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * 搜索词（已去空白、截断到 100 字）
     */
    private String keyword;

    /**
     * 搜索发生的小时时间桶，同一用户同一关键词同一小时只保留一条记录。
     */
    private LocalDateTime hourBucket;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
