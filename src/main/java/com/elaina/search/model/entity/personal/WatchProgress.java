package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 连续内容观看进度：一部作品一行，记录上次看到第几集/章以及播放到第几秒
 *
 * @author elaina
 */
@TableName(value = "watch_progress")
@Data
public class WatchProgress implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * novel / comic / anime / drama
     */
    private String contentType;

    /**
     * 作品标识（详情地址），与内容类型一起唯一定位一部作品
     */
    private String contentKey;

    private String title;

    private String coverUrl;

    private String detailUrl;

    private String sourceName;

    /**
     * 集/章序号
     */
    private Integer unitIndex;

    private String unitTitle;

    private String unitUrl;

    /**
     * 视频播放秒数；小说/漫画章节类固定 0
     */
    private Integer positionSeconds;

    private Integer durationSeconds;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
