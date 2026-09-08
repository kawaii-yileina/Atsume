package com.elaina.search.ai;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.TasteProfileVO;
import com.elaina.search.service.FavoriteService;
import com.elaina.search.service.TasteProfileService;
import com.elaina.search.utils.FavoriteKeyUtils;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 发掘工具集（创新特性：自主发掘）——依据口味画像跨脚本源拉取新内容
 * <p>排除规则：已收藏内容不再推送（一次批量 IO 判定）；候选直接进结果缓存，
 * 以既有结果卡片形态展示给用户。跨会话"已推送"去重与 Feed 池在 A3.3 落地。</p>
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
     * 已收藏条目（一次批量 IO）与缺失内容键的条目排除，总量截断
     */
    private List<AgentChatResponse.ResultBlock> discoverByKeywords(List<String> keywords, long userId) {
        List<Object> candidates = new ArrayList<>();
        for (String keyword : keywords) {
            for (String type : List.of(SearchTypeEnum.ILLUSTRATION.getValue(), SearchTypeEnum.ALBUM.getValue())) {
                TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
                if (dataSource == null) {
                    continue;
                }
                try {
                    candidates.addAll(dataSource.doSearch(keyword, 1, PER_QUERY_SIZE).getRecords());
                } catch (Exception e) {
                    // 单源失败隔离：发掘是尽力而为
                    log.warn("discover source failed, type={}, reason={}", type, e.getMessage());
                }
            }
        }
        // 排除已收藏：键与收藏 content-key 严格对齐，一次批量 IO
        record Candidate(Object item, String type, String key) {
        }
        List<Candidate> filtered = candidates.stream()
                .map(item -> new Candidate(item, typeOf(item), FavoriteKeyUtils.extract(item)))
                .filter(candidate -> StringUtils.isNotBlank(candidate.key()))
                .toList();
        Set<String> favorited = new HashSet<>(favoriteService.listExistingKeys(
                userId, filtered.stream()
                        .map(candidate -> {
                            FavoriteExistsRequest.Item item = new FavoriteExistsRequest.Item();
                            item.setContentType(candidate.type());
                            item.setContentKey(candidate.key());
                            return item;
                        })
                        .toList()));
        // 组装结果块（illustration/album 各一块；空块不上屏）
        List<AgentChatResponse.ResultBlock> blocks = new ArrayList<>();
        for (String type : List.of(SearchTypeEnum.ILLUSTRATION.getValue(), SearchTypeEnum.ALBUM.getValue())) {
            List<Object> items = filtered.stream()
                    .filter(candidate -> candidate.type().equals(type))
                    .filter(candidate -> !favorited.contains(candidate.type() + ":" + candidate.key()))
                    .limit(MAX_TOTAL)
                    .map(Candidate::item)
                    .toList();
            if (!items.isEmpty()) {
                blocks.add(new AgentChatResponse.ResultBlock(type, items));
            }
        }
        return blocks;
    }

    /**
     * 条目 → 类型（GalleryItem.kind=gallery → album，其余 illustration）
     */
    private String typeOf(Object item) {
        if (item instanceof GalleryItem galleryItem && "gallery".equals(galleryItem.getKind())) {
            return SearchTypeEnum.ALBUM.getValue();
        }
        return SearchTypeEnum.ILLUSTRATION.getValue();
    }
}
