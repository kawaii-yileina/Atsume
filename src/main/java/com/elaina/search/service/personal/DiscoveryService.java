package com.elaina.search.service.personal;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.model.vo.personal.DiscoveryItemVO;

/**
 * 发掘池服务（创新特性：自主发掘的跨会话闭环）
 *
 * @author elaina
 */
public interface DiscoveryService {

    /**
     * 候选入池：按用户+内容键去重（已推送过的永不重复推送），入库时补充来源关键词与状态
     *
     * @param items   实体（需已填 searchType/contentKey/title/coverUrl/detailUrl/source/tagsJson）
     * @param keyword 发掘来源关键词
     * @return 实际新入池条数
     */
    int saveCandidates(long userId, List<DiscoveryItem> items, String keyword);

    /**
     * 过滤出"从未推送过"的内容键（跨会话去重）
     */
    Set<String> filterExistingKeys(long userId, List<String> contentKeys);

    /**
     * 我的发掘 Feed（pending 状态，最新在前）
     */
    List<DiscoveryItemVO> getFeed(long userId, int limit);

    /**
     * 反馈：like → 强化该条目标签与来源关键词画像权重；dislike → 弱化。
     * 反馈后条目状态更新（不再出现在 Feed）
     */
    boolean feedback(long userId, long itemId, String action);

    /**
     * 管理端：全用户发掘内容分页（可按状态过滤）
     */
    IPage<DiscoveryItem> adminPage(long current, long pageSize, String status);

    /**
     * 管理端：下架（remove）/恢复（restore）发掘内容；下架后所有用户 Feed 不可见
     */
    boolean moderate(long itemId, boolean remove);
}
