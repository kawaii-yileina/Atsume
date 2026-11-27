package com.elaina.search.model.entity.personal;

import java.io.Serializable;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/**
 * 跨源收藏实体：album/illustration/post/user/web 等内容统一沉淀（创新特性①）
 *
 * @author elaina
 */
@TableName(value = "favorite_item")
@Data
public class FavoriteItem implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * 内容类型（post/album/illustration/web/user/picture）
     */
    private String contentType;

    /**
     * 来源标识（atsume/cosplaytele/danbooru...）
     */
    private String source;

    /**
     * 来源内容唯一键（图集/作品/图片 id 或外站详情 URL）
     */
    private String contentKey;

    private String title;

    private String coverUrl;

    private String detailUrl;

    /**
     * 收藏分类：wish=想看 / watching=在看 / watched=看过；历史数据迁移后统一为 wish。
     */
    private String status;

    /**
     * 统一标签 json 数组（异站 tag 归一后）
     */
    private String tags;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    private Integer isDelete;
}
