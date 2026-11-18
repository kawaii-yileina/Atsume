package com.elaina.search.model.vo.search;

import java.time.LocalDateTime;

/**
 * 搜索历史条目（仅返回给记录所属用户）
 *
 * @param id         历史记录 id（删除单条用）
 * @param keyword    搜索词
 * @param createTime 首次搜索时间
 * @param updateTime 最近搜索时间
 * @author elaina
 */
public record SearchHistoryVO(Long id, String keyword, LocalDateTime createTime, LocalDateTime updateTime) {
}
