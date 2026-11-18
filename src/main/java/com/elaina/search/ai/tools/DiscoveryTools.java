package com.elaina.search.ai.tools;
import com.elaina.search.ai.agent.AgentChatResponse;
import com.elaina.search.ai.agent.AgentResultCache;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.personal.TasteProfileVO;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.utils.security.FavoriteKeyUtils;
import com.elaina.search.utils.text.JsonUtils;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 发掘工具集（创新特性：自主发掘）——依据口味画像跨脚本源拉取新内容
 * 排除规则：已收藏（一次批量 IO）与发掘池已推送内容（跨会话去重）不再推送；
 * 候选入池（discovery_item，供 Feed 页跨会话浏览与喜好反馈）并以结果卡片即时展示。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class DiscoveryTools {

    /**
     * 发掘候选的关键词数上限（画像 Top-K）
     */
    private static final int MAX_KEYWORDS = 3;

    /**
     * 每关键词每源拉取条数
     */
    private static final int PER_QUERY_SIZE = 5;

    /**
     * 单次发掘总条数上限
     */
    private static final int MAX_TOTAL = 12;

    private final DataSourceRegistry dataSourceRegistry;

    private final TasteProfileService tasteProfileService;

    private final FavoriteService favoriteService;

    private final DiscoveryService discoveryService;

    private final AgentResultCache agentResultCache;

    @Tool("自主发掘新内容：默认按口味画像的偏好关键词跨插画/图集源拉取未收藏的新内容；"
            + "也可显式传入关键词定向发掘。适合「帮我找点新鲜的 X」类请求")
    public String discoverNewContent(@ToolMemoryId String sessionId,
                                     @P("发掘关键词（可选；不传则按口味画像自动选择）") String keywordHint) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户，发掘失败";
        }
        // 1. 关键词来源：显式 hint 优先，否则取画像 Top-K
        List<String> keywords = new ArrayList<>();
        if (StringUtils.isNotBlank(keywordHint)) {
            keywords.add(StringUtils.normalizeSpace(keywordHint.trim()));
        } else {
            TasteProfileVO profile = tasteProfileService.getMyProfile(userId);
            keywords = profile.getKeywords().stream()
                    .limit(MAX_KEYWORDS)
                    .map(TasteProfileVO.KeywordWeight::getKeyword)
                    .toList();
        }
        if (keywords.isEmpty()) {
            return "你的口味画像还是空的，也不知道想发掘什么。可以先告诉我感兴趣的关键词，"
                    + "或先搜索/收藏几次让画像沉淀";
        }

        // 2. 跨脚本源拉取候选（illustration/album），已收藏与空键排除
        List<AgentChatResponse.ResultBlock> discovered = discoverByKeywords(keywords, userId);
        if (discovered.isEmpty() || discovered.stream().allMatch(block -> block.getItems().isEmpty())) {
            return "按关键词 [" + String.join(", ", keywords) + "] 没有发掘到未收藏的新内容，"
                    + "可以换个关键词试试";
        }
        discovered.forEach(block -> agentResultCache.append(sessionId, block));
        int total = discovered.stream().mapToInt(block -> block.getItems().size()).sum();
        log.info("agent discover, userId={}, keywords={}, total={}", userId, keywords, total);
        return "已发掘 " + total + " 条新内容（依据关键词 [" + String.join(", ", keywords)
                + "]，已排除你收藏过的），已展示给用户；请用一句话概括这些结果";
    }

    /**
     * 按关键词跨源发掘：每个关键词在 illustration/album 各取一页，
     * 已收藏（批量 IO）与已推送过（发掘池跨会话去重）的条目排除，
     * 候选入池（供 Feed 页跨会话浏览）并以结果卡片即时展示
     */
    private List<AgentChatResponse.ResultBlock> discoverByKeywords(List<String> keywords, long userId) {
        // keyword → (type, item) 候选（LinkedHashMap 保持顺序）
        java.util.LinkedHashMap<String, List<TypedItem>> perKeyword = new java.util.LinkedHashMap<>();
        for (String keyword : keywords) {
            List<TypedItem> items = new ArrayList<>();
            for (String type : List.of(SearchTypeEnum.ILLUSTRATION.getValue(), SearchTypeEnum.ALBUM.getValue())) {
                TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
                if (dataSource == null) {
                    continue;
                }
                try {
                    for (Object item : dataSource.doSearch(keyword, 1, PER_QUERY_SIZE,
                            SearchContext.of(userId)).getRecords()) {
                        items.add(new TypedItem(item, type));
                    }
                } catch (Exception e) {
                    // 单源失败隔离：发掘是尽力而为
                    log.warn("discover source failed, type={}, reason={}", type, e.getMessage());
                }
            }
            perKeyword.put(keyword, items);
        }

        // 已收藏排除：键与收藏 content-key 严格对齐，一次批量 IO
        List<TypedItem> all = perKeyword.values().stream().flatMap(List::stream).toList();
        Set<String> favorited = new HashSet<>(favoriteService.listExistingKeys(
                userId, all.stream()
                        .map(typed -> {
                            FavoriteExistsRequest.Item item = new FavoriteExistsRequest.Item();
                            item.setContentType(typed.type());
                            item.setContentKey(FavoriteKeyUtils.extract(typed.item()));
                            return item;
                        })
                        .toList()));
        // 跨会话去重：发掘池中已存在的键不再即时展示（saveCandidates 仍会静默幂等）
        Set<String> pushed = discoveryService.filterExistingKeys(userId,
                all.stream().map(typed -> FavoriteKeyUtils.extract(typed.item()))
                        .filter(StringUtils::isNotBlank)
                        .distinct()
                        .toList());

        // 组装：入池（跨会话去重）+ 即时卡片
        List<AgentChatResponse.ResultBlock> blocks = new ArrayList<>();
        for (String type : List.of(SearchTypeEnum.ILLUSTRATION.getValue(), SearchTypeEnum.ALBUM.getValue())) {
            List<Object> items = new ArrayList<>();
            for (var entry : perKeyword.entrySet()) {
                List<DiscoveryItem> poolItems = new ArrayList<>();
                for (TypedItem typed : entry.getValue()) {
                    if (!typed.type().equals(type)) {
                        continue;
                    }
                    String key = FavoriteKeyUtils.extract(typed.item());
                    if (StringUtils.isBlank(key) || favorited.contains(typed.type() + ":" + key)
                            || pushed.contains(key)) {
                        continue;
                    }
                    items.add(typed.item());
                    poolItems.add(toPoolItem(typed.item(), type, key));
                }
                if (!poolItems.isEmpty()) {
                    discoveryService.saveCandidates(userId, poolItems, entry.getKey());
                }
            }
            // 同类型去重（多个关键词可能命中同一内容）
            List<Object> distinct = items.stream()
                    .collect(java.util.stream.Collectors.toMap(
                            item -> FavoriteKeyUtils.extract(item), item -> item,
                            (first, second) -> first, java.util.LinkedHashMap::new))
                    .values().stream().toList();
            distinct = distinct.stream().limit(MAX_TOTAL).toList();
            if (!distinct.isEmpty()) {
                blocks.add(new AgentChatResponse.ResultBlock(type, distinct));
            }
        }
        return blocks;
    }

    /**
     * 候选条目 → 发掘池实体（键规则与收藏 content-key 严格对齐）
     */
    private DiscoveryItem toPoolItem(Object item, String type, String contentKey) {
        DiscoveryItem poolItem = new DiscoveryItem();
        poolItem.setSearchType(type);
        poolItem.setContentKey(contentKey);
        if (item instanceof GalleryItem galleryItem) {
            poolItem.setTitle(galleryItem.getTitle());
            poolItem.setCoverUrl(galleryItem.getThumbUrl());
            poolItem.setDetailUrl(galleryItem.getUrl());
            poolItem.setSource(galleryItem.getSourceName());
            poolItem.setTagsJson(JsonUtils.toJson(
                    galleryItem.getTags() == null ? List.of() : galleryItem.getTags()));
        }
        return poolItem;
    }

    /**
     * 条目 + 类型对（发掘过程中类型与条目成对流动）
     */
    private record TypedItem(Object item, String type) {
    }
}
