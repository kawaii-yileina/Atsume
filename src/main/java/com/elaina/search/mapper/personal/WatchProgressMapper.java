package com.elaina.search.mapper.personal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.personal.WatchProgress;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 观看进度数据库操作。
 *
 * @author elaina
 */
public interface WatchProgressMapper extends BaseMapper<WatchProgress> {

    /**
     * 按内容键查询（包含逻辑删除之外的全部记录）。
     */
    @Select("select * from watch_progress where content_type = #{contentType} "
            + "and content_key = #{contentKey} limit 1")
    WatchProgress selectOneByKey(@Param("contentType") String contentType,
                                 @Param("contentKey") String contentKey);
}
