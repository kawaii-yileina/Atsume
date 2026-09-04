package com.elaina.search.datasource.web;

import java.util.List;

/**
 * 搜索引擎策略接口（策略模式）
 * <p>新增引擎 = 新建实现类，由 WebEngineRegistry 自动发现，主链路零改动（OCP）。</p>
 *
 * @author elaina
 */
public interface WebEngineStrategy {

    /**
     * 引擎标识（写入 WebResult.source，前端据此展示来源 Tag）
     */
    String engine();

    /**
     * 检索网页结果
     *
     * @param keyword 关键词（调用方已脱敏）
     * @param limit   最多返回条数
     * @return 结果列表（引擎失败时由上层降级，实现类可抛异常）
     */
    List<WebResult> search(String keyword, int limit);
}
