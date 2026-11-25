package com.elaina.search.service.personal;

import java.util.List;

import com.elaina.search.model.dto.subscription.SubscriptionAddRequest;
import com.elaina.search.model.vo.personal.SubscriptionVO;

/**
 * 订阅更新流服务（创新特性②）：关键词 + 数据源的自动盯梢。
 *
 * 方案：定时巡检每个到期订阅的最新一页结果，与快照键集合做 diff，
 * 新增条目计入 newCount（红点），用户查看后清零。
 * 桌面版单用户，订阅不再按用户隔离。
 *
 * @author elaina
 */
public interface SubscriptionService {

    /**
     * 新增订阅（幂等：同源同关键词重复添加返回已存在 id）。
     */
    long addSubscription(SubscriptionAddRequest addRequest);

    /**
     * 订阅列表（newCount 多的在前）。
     */
    List<SubscriptionVO> listMine();

    /**
     * 删除订阅。
     */
    boolean removeSubscription(long id);

    /**
     * 标记已读：红点清零。
     */
    boolean markRead(long id);

    /**
     * 立即检查一次指定订阅（用户手动触发）。
     */
    SubscriptionVO checkNow(long id);

    /**
     * 未读订阅总数（导航红点用）。
     */
    long unreadCount();

    /**
     * 巡检所有到期订阅（定时任务入口；单订阅失败不影响其余）。
     */
    void pollDueSubscriptions();
}
