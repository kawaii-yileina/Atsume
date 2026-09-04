package com.elaina.search.datasource.web;

/**
 * 网页搜索结果（多引擎统一模型）
 * <p>不同搜索引擎的字段结构各异，各策略负责映射为该统一模型后输出。</p>
 *
 * @param title   结果标题
 * @param snippet 摘要（两行内）
 * @param url     原始链接
 * @param source  来源引擎标识（bing / baidu / sogou / api）
 * @author elaina
 */
public record WebResult(String title, String snippet, String url, String source) {
}
