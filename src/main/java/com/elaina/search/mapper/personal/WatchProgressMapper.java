package com.elaina.search.mapper.personal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.personal.WatchProgress;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 观看进度 Mapper
 *
 * @author elaina
 */
public interface WatchProgressMapper extends BaseMapper<WatchProgress> {

    @Select("select * from watch_progress where user_id = #{userId} "
            + "and content_type = #{contentType} and content_key = #{contentKey} limit 1")
    WatchProgress selectOneByKey(@Param("userId") long userId,
                                 @Param("contentType") String contentType,
                                 @Param("contentKey") String contentKey);
}
