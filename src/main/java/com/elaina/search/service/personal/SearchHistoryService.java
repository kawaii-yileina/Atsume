package com.elaina.search.service.personal;

import java.util.List;

import com.elaina.search.model.vo.search.HotKeywordVO;
import com.elaina.search.model.vo.search.SearchHistoryVO;

/**
 * 搜索历史与热词服务（需求 R10）
 *
 * 历史仅本人可见；热词为全站聚合结果，不暴露任何用户身份。
 *
 * @author elaina
 */
public interface SearchHistoryService {

    /**
     * 记录一次搜索（登录用户才记录；失败只告警，绝不影响搜索主流程）
     *
     * @param userId  用户 id，null 表示匿名（直接忽略）
     * @param keyword 原始搜索词
     */
    void record(Long userId, String keyword);

    /**
     * 当前用户最近搜索历史（按最近搜索时间倒序）
     *
     * @param userId 用户 id
     * @param limit  条数（服务内做上限保护）
     */
    List<SearchHistoryVO> listMy(Long userId, int limit);

    /**
     * 删除单条历史；只能删除自己的记录
     *
     * @return 是否删除成功（记录不存在或不属于该用户时返回 false）
     */
    boolean remove(Long userId, Long id);

    /**
     * 清空当前用户全部历史
     *
     * @return 删除条数
     */
    int clear(Long userId);

    /**
     * 全站热搜词（按近期搜索次数倒序，带本地缓存）
     *
     * @param limit 条数（服务内做上限保护）
     */
    List<HotKeywordVO> listHot(int limit);

    /**
     * 相关搜索词
     *
     * 登录用户只从本人历史中匹配，避免跨用户泄露搜索词；
     * 匿名用户只从已公开的热词中按包含关系筛选。
     *
     * @param userId 当前登录用户 id；匿名传 null
     * @param prefix 用户输入（服务内做长度保护）
     * @param limit  条数（服务内做上限保护）
     */
    List<HotKeywordVO> listSuggestions(Long userId, String prefix, int limit);
}
