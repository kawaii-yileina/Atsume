package com.elaina.search.model.vo.search;

/**
 * 热词 / 相关搜索词（全局聚合结果，不含任何用户身份信息）
 *
 * @param keyword 搜索词
 * @param count   近期搜索次数
 * @author elaina
 */
public record HotKeywordVO(String keyword, long count) {
}
