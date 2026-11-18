package com.elaina.search.ai.tools;
import com.elaina.search.ai.agent.AgentChatResponse;
import com.elaina.search.ai.agent.AgentResultCache;

import java.util.List;
import java.util.stream.Collectors;

import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.subscription.SubscriptionAddRequest;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.model.vo.personal.SubscriptionVO;
import com.elaina.search.model.vo.personal.TasteProfileVO;
import com.elaina.search.model.vo.user.UserVO;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.SubscriptionService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.utils.security.FavoriteKeyUtils;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 站内能力工具集（用户定位决策：网站所有功能 Agent 都能控制，做比通用 Agent 更好的站点专属 Agent）
 * 当前开放：跨源收藏（基于最近一轮搜索结果）/ 订阅管理 / 口味画像查看与清除。
 * 所有写操作仅作用于当前会话用户（@ToolMemoryId 解析），无越权面。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SiteCapabilityTools {

    private final AgentResultCache agentResultCache;

    private final FavoriteService favoriteService;

    private final SubscriptionService subscriptionService;

    private final TasteProfileService tasteProfileService;

    @Tool("收藏最近一轮搜索结果中的某一条：resultType 为已展示的结果块类型（如 illustration/album/picture/web），"
            + "itemIndex 为该类型结果中的序号（从 1 开始）。仅当用户明确表达收藏意图时调用")
    public String addToFavorites(@ToolMemoryId String sessionId,
                                 @P("结果类型") String resultType,
                                 @P("序号（从 1 开始）") int itemIndex) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户，收藏失败";
        }
        // 从最近一轮结果块中定位目标条目（块缓存为非破坏性副本，跨轮可用）
        List<AgentChatResponse.ResultBlock> blocks = agentResultCache.getLatest(sessionId);
        AgentChatResponse.ResultBlock target = blocks.stream()
                .filter(block -> block.getType().equals(resultType))
                .findFirst()
                .orElse(null);
        if (target == null) {
            String available = blocks.stream()
                    .map(AgentChatResponse.ResultBlock::getType)
                    .distinct()
                    .collect(Collectors.joining(", "));
            return "最近一轮没有类型为 " + resultType + " 的结果，可用的类型：" + available;
        }
        List<?> items = target.getItems();
        if (itemIndex < 1 || itemIndex > items.size()) {
            return "序号超出范围：该类型共 " + items.size() + " 条（1~" + items.size() + "）";
        }
        Object item = items.get(itemIndex - 1);
        String contentKey = FavoriteKeyUtils.extract(item);
        if (StringUtils.isBlank(contentKey)) {
            return "该条目无法收藏（缺少内容标识）";
        }
        FavoriteAddRequest addRequest = buildFavoriteRequest(resultType, item, contentKey);
        if (addRequest == null) {
            return "该条目类型暂不支持收藏";
        }
        favoriteService.addFavorite(addRequest, userId);
        log.info("agent favorite, userId={}, type={}, key length={}", userId, resultType, contentKey.length());
        return "已收藏：" + StringUtils.defaultIfBlank(addRequest.getTitle(), contentKey);
    }

    /**
     * 结果条目 → 收藏请求（键规则与卡片 content-key 严格对齐，复用 FavoriteKeyUtils）
     */
    private FavoriteAddRequest buildFavoriteRequest(String type, Object item, String contentKey) {
        FavoriteAddRequest addRequest = new FavoriteAddRequest();
        addRequest.setContentType(type);
        addRequest.setContentKey(contentKey);
        if (item instanceof GalleryItem galleryItem) {
            addRequest.setSource(StringUtils.defaultIfBlank(galleryItem.getSourceName(), "gallery"));
            addRequest.setTitle(galleryItem.getTitle());
            addRequest.setCoverUrl(galleryItem.getThumbUrl());
            addRequest.setDetailUrl(galleryItem.getUrl());
            addRequest.setTags(galleryItem.getTags());
            return addRequest;
        }
        if (item instanceof Picture picture) {
            addRequest.setSource("bing");
            addRequest.setTitle(picture.getTitle());
            addRequest.setCoverUrl(picture.getUrl());
            addRequest.setDetailUrl(picture.getUrl());
            return addRequest;
        }
        if (item instanceof WorkItem workItem) {
            addRequest.setSource(StringUtils.defaultIfBlank(workItem.getSourceName(), "work"));
            addRequest.setTitle(workItem.getTitle());
            addRequest.setCoverUrl(workItem.getCoverUrl());
            addRequest.setDetailUrl(workItem.getDetailUrl());
            addRequest.setTags(workItem.getTags());
            return addRequest;
        }
        if (item instanceof WebResult webResult) {
            addRequest.setSource(webResult.source());
            addRequest.setTitle(webResult.title());
            addRequest.setDetailUrl(webResult.url());
            return addRequest;
        }
        if (item instanceof PostVO postVO) {
            addRequest.setSource("nexus");
            addRequest.setTitle(postVO.getTitle());
            return addRequest;
        }
        if (item instanceof UserVO userVO) {
            addRequest.setSource("nexus");
            addRequest.setTitle(userVO.getUserName());
            return addRequest;
        }
        return null;
    }

    @Tool("查看我的订阅列表（关键词 + 数据源 + 未读新内容数）")
    public String listMySubscriptions(@ToolMemoryId String sessionId) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户";
        }
        List<SubscriptionVO> subs = subscriptionService.listMine(userId);
        if (subs.isEmpty()) {
            return "你还没有订阅。可以用 addMySubscription 创建（来源更新会自动提醒）";
        }
        return subs.stream()
                .map(sub -> "- [" + sub.getId() + "] " + sub.getKeyword() + " @ " + sub.getSearchType()
                        + (sub.getNewCount() > 0 ? "（" + sub.getNewCount() + " 条新内容）" : ""))
                .collect(Collectors.joining("\n"));
    }

    @Tool("新增订阅：来源更新时自动提醒。searchType 必须是可订阅类型（album/illustration/picture/web）")
    public String addMySubscription(@ToolMemoryId String sessionId,
                                    @P("数据源类型") String searchType,
                                    @P("订阅关键词") String keyword) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户，订阅失败";
        }
        SubscriptionAddRequest addRequest = new SubscriptionAddRequest();
        addRequest.setSearchType(searchType);
        addRequest.setKeyword(keyword);
        long id = subscriptionService.addSubscription(addRequest, userId);
        return "订阅成功（id=" + id + "）：" + keyword + " @ " + searchType;
    }

    @Tool("删除订阅：仅当用户明确要求取消某个订阅时调用，id 来自 listMySubscriptions")
    public String removeMySubscription(@ToolMemoryId String sessionId,
                                       @P("订阅 id") long subscriptionId) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户";
        }
        boolean removed = subscriptionService.removeSubscription(subscriptionId, userId);
        return removed ? "已取消订阅 " + subscriptionId : "订阅不存在或不属于你";
    }

    @Tool("查看我的口味画像（偏好标签/关键词与权重，来自我的搜索/收藏/订阅行为）")
    public String getMyTasteProfile(@ToolMemoryId String sessionId) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户";
        }
        TasteProfileVO profile = tasteProfileService.getMyProfile(userId);
        StringBuilder report = new StringBuilder("口味画像：\n");
        if (!profile.getTags().isEmpty()) {
            report.append("- 偏好标签：").append(profile.getTags().stream()
                    .map(t -> t.getTag() + "(" + t.getWeight() + ")")
                    .collect(Collectors.joining(", "))).append("\n");
        }
        if (!profile.getKeywords().isEmpty()) {
            report.append("- 偏好关键词：").append(profile.getKeywords().stream()
                    .map(k -> k.getKeyword() + "(" + k.getWeight() + ")")
                    .collect(Collectors.joining(", ")));
        }
        if (profile.getTags().isEmpty() && profile.getKeywords().isEmpty()) {
            report.append("（还是空的：多搜索、收藏、订阅会自动沉淀）");
        }
        return report.toString();
    }

    @Tool("一键清除口味画像：仅当用户明确要求清除/重置画像时调用，清除后随行为重新沉淀")
    public String clearMyTasteProfile(@ToolMemoryId String sessionId) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户";
        }
        tasteProfileService.clearMyProfile(userId);
        return "画像已清除，后续行为会重新沉淀";
    }
}
