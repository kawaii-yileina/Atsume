package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 口味画像实体（创新特性：个性化发掘的数据底座）
 * 隐私红线：仅沉淀显式行为（搜索关键词/收藏标签/订阅关键词），
 * 不使用对话正文；用户可在个人中心查看并一键清除。
 *
 * @author elaina
 */
@TableName(value = "taste_profile")
@Data
public class TasteProfile implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /**
     * 偏好标签 JSON：[{"tag":"...","weight":3}]（权重带衰减，上限 999）
     */
    private String tagsJson;

    /**
     * 偏好关键词 JSON：[{"keyword":"...","weight":3}]
     */
    private String keywordsJson;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
