package com.elaina.search.mapper.personal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.personal.FavoriteItem;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 跨源收藏数据库操作
 *
 * @author elaina
 */
public interface FavoriteItemMapper extends BaseMapper<FavoriteItem> {
    @Select("select * from favorite_item where user_id=#{userId} and content_type=#{contentType} and content_key=#{contentKey}")
    FavoriteItem selectOneIncludeDelete(@Param("userId") Long userId,
                                               @Param("contentType") String contentType,
                                               @Param("contentKey") String contentKey);
    @Update("UPDATE favorite_item SET is_delete = 0 WHERE id = #{id}")
    int unDelete(@Param("id") Long id);
}
