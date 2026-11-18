package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 发掘池条目（创新特性：自主发掘的跨会话候选池）
 * 同一用户同一内容只入池一次（uk），喜欢/不喜欢反馈后保留状态用于画像回写与去重。
 *
 * @author elaina
 */
@TableName(value = "discovery_item")
@Data
public class DiscoveryItem implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * 内容类型（album/illustration）
     */
    private String searchType;

    /**
     * 内容唯一键（与收藏 content-key 对齐，发掘去重依据）
     */
    private String contentKey;

    private String title;

    private String coverUrl;

    private String detailUrl;

    /**
     * 来源展示名
     */
    private String source;

    /**
     * 条目标签 JSON 数组（反馈回写画像用）
     */
    private String tagsJson;

    /**
     * 发掘来源关键词（反馈回写画像用）
     */
    private String sourceKeyword;

    /**
     * pending / liked / disliked
     */
    private String status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
