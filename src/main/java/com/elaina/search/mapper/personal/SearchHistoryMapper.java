package com.elaina.search.mapper.personal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.personal.SearchHistory;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 搜索历史数据库操作。
 *
 * @author elaina
 */
public interface SearchHistoryMapper extends BaseMapper<SearchHistory> {

    /**
     * 刷新同一小时同一关键词的最近搜索时间。
     *
     * @param keyword    搜索词
     * @param hourBucket 小时时间桶
     * @param updateTime 最近搜索时间
     * @return 影响行数
     */
    @Update("UPDATE search_history SET update_time = #{updateTime} "
            + "WHERE keyword = #{keyword} AND hour_bucket = #{hourBucket}")
    int touch(@Param("keyword") String keyword,
              @Param("hourBucket") String hourBucket,
              @Param("updateTime") String updateTime);

    /**
     * 插入一条新的搜索历史，唯一索引负责兜住并发重复。
     *
     * @param keyword    搜索词
     * @param hourBucket 小时时间桶
     * @param createTime 首次搜索时间
     * @param updateTime 最近搜索时间
     * @return 影响行数
     */
    @Insert("INSERT INTO search_history (keyword, hour_bucket, create_time, update_time) "
            + "VALUES (#{keyword}, #{hourBucket}, #{createTime}, #{updateTime})")
    int insertRow(@Param("keyword") String keyword,
                  @Param("hourBucket") String hourBucket,
                  @Param("createTime") String createTime,
                  @Param("updateTime") String updateTime);

    /**
     * 只保留最近 keep 条历史（按最近搜索时间倒序），避免本机无限膨胀。
     *
     * @param keep 保留条数
     * @return 删除条数
     */
    @Delete("DELETE FROM search_history WHERE id NOT IN ("
            + "SELECT id FROM (SELECT id FROM search_history "
            + "ORDER BY update_time DESC LIMIT #{keep}) keep_ids)")
    int trim(@Param("keep") int keep);
}
