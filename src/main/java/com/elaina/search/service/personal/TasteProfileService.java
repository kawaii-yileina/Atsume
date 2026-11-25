package com.elaina.search.service.personal;

import com.elaina.search.model.vo.personal.TasteProfileVO;

import java.util.List;

/**
 * 口味画像服务（创新特性：个性化发掘的数据底座）。
 *
 * 沉淀规则：仅显式行为（搜索关键词 / 收藏标签 / 订阅关键词）；
 * 权重带时间衰减（每次写入其余条目 ×0.9），天然遗忘冷偏好。
 * 隐私红线：可查看、可一键清除；记录动作绝不影响主流程（静默降级）。
 * 桌面版单用户，画像就是本机画像。
 *
 * @author elaina
 */
public interface TasteProfileService {

    /**
     * 记录一次搜索关键词（agent 工具搜索 / 站内搜索统一入口）。
     */
    void recordSearchKeyword(String keyword);

    /**
     * 记录收藏动作携带的标签（收藏是强偏好信号）。
     */
    void recordFavoriteTags(List<String> tags);

    /**
     * 负反馈：发掘 Feed“不喜欢”时弱化相关关键词/标签权重（权重归零即遗忘）。
     */
    void recordDislikeKeywords(List<String> keywords);

    /**
     * 本机画像（无画像返回空列表结构）。
     */
    TasteProfileVO getMyProfile();

    /**
     * 一键清除画像（隐私红线）。
     */
    boolean clearMyProfile();
}
