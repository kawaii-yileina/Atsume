package com.elaina.search.service.personal;

import java.util.List;

import com.elaina.search.model.vo.search.HotKeywordVO;
import com.elaina.search.model.vo.search.SearchHistoryVO;

/**
 * 搜索历史与热词服务（需求 R10）。
 *
 * 桌面版单用户，历史就是本机历史；热词为本地聚合结果。
 *
 * @author elaina
 */
public interface SearchHistoryService {

    /**
     * 记录一次搜索（失败只告警，绝不影响搜索主流程）。
     *
     * @param keyword 原始搜索词
     */
    void record(String keyword);

    /**
     * 最近搜索历史（按最近搜索时间倒序）。
     *
     * @param limit 条数（服务内做上限保护）
     */
    List<SearchHistoryVO> listMy(int limit);

    /**
     * 删除单条历史。
     *
     * @return 是否删除成功
     */
    boolean remove(Long id);

    /**
     * 清空全部历史。
     *
     * @return 删除条数
     */
    int clear();

    /**
     * 热搜词（按近期搜索次数倒序，带本地缓存）。
     *
     * @param limit 条数（服务内做上限保护）
     */
    List<HotKeywordVO> listHot(int limit);

    /**
     * 相关搜索词：从本机历史中按前缀匹配。
     *
     * @param prefix 用户输入（服务内做长度保护）
     * @param limit  条数（服务内做上限保护）
     */
    List<HotKeywordVO> listSuggestions(String prefix, int limit);
}
