package com.elaina.search.mapper.content;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.model.entity.content.Post;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 帖子数据库操作
 *
 * @author elaina
 */
public interface PostMapper extends BaseMapper<Post> {

    /**
     * 查询指定时间后的变更记录（含逻辑删除，不走 @TableLogic 过滤），用于增量同步 ES
     */
    @Select("SELECT * FROM post WHERE update_time > #{minUpdateTime} ORDER BY update_time ASC")
    Page<Post> listPostWithDelete(Page<Post> page, @Param("minUpdateTime") LocalDateTime minUpdateTime);
}
