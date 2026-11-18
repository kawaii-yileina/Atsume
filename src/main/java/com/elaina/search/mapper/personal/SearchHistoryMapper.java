package com.elaina.search.mapper.personal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.personal.SearchHistory;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 搜索历史数据库操作
 *
 * @author elaina
 */
public interface SearchHistoryMapper extends BaseMapper<SearchHistory> {

    /**
     * 记录一次搜索：依赖 uk_search_history 做"按小时插入或刷新时间"，避免先查后写的并发丢失
     *
     * @param userId  用户 id
     * @param keyword 搜索词
     * @return 影响行数
     */
    @Insert("INSERT INTO search_history (user_id, keyword, hour_bucket, create_time, update_time) "
            + "VALUES (#{userId}, #{keyword}, "
            + "FROM_UNIXTIME(UNIX_TIMESTAMP() - MOD(UNIX_TIMESTAMP(), 3600)), "
            + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP) "
            + "ON DUPLICATE KEY UPDATE update_time = CURRENT_TIMESTAMP")
    int upsert(@Param("userId") Long userId, @Param("keyword") String keyword);

    /**
     * 只保留某用户最近 keep 条历史（按最近搜索时间倒序），避免单账号无限膨胀
     *
     * @param userId 用户 id
     * @param keep   保留条数
     * @return 删除条数
     */
    @Delete("DELETE FROM search_history WHERE user_id = #{userId} AND id NOT IN ("
            + "SELECT id FROM (SELECT id FROM search_history WHERE user_id = #{userId} "
            + "ORDER BY update_time DESC LIMIT #{keep}) keep_ids)")
    int trim(@Param("userId") Long userId, @Param("keep") int keep);
}
