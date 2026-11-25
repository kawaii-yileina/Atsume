package com.elaina.search.mapper.script;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.elaina.search.model.entity.script.ScriptSourceHistory;

/**
 * 脚本源码历史数据库操作。
 *
 * @author elaina
 */
public interface ScriptSourceHistoryMapper extends BaseMapper<ScriptSourceHistory> {

    /**
     * 只保留最近 keep 份快照：源码历史是排障手段，不需要无限增长。
     */
    @Delete("""
            DELETE FROM script_source_history
            WHERE source_id = #{sourceId}
              AND id NOT IN (
                SELECT id FROM script_source_history
                WHERE source_id = #{sourceId}
                ORDER BY id DESC
                LIMIT #{keep}
              )
            """)
    int prune(@Param("sourceId") Long sourceId, @Param("keep") int keep);
}
