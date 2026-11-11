package com.elaina.search.datasource;

/**
 * 可选来源项（搜索源筛选用）：脚本源的可选粒度，供前端渲染多选
 *
 * @param name        来源标识（脚本名，作为筛选值回传）
 * @param displayName 展示名
 * @author elaina
 */
public record SourceOption(String name, String displayName) {
}
