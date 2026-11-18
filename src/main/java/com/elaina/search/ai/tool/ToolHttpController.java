package com.elaina.search.ai.tool;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.entity.user.User;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.elaina.search.ai.proxy.AiPyProperties;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.manager.SearchFacade;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.subscription.SubscriptionAddRequest;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.test.ScriptTestRunner;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.service.personal.DiscoveryService;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.service.personal.SubscriptionService;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.utils.security.FavoriteKeyUtils;
import com.elaina.search.utils.text.JsonUtils;

import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 单体提供给 Python AI 的内部工具 HTTP 入口。
 */
@RestController
@RequestMapping("/internal/tools")
@Slf4j
public class ToolHttpController {

    @Resource
    private AiPyProperties aiPyProperties;

    @Resource
    private SearchFacade searchFacade;

    @Resource
    private DataSourceRegistry dataSourceRegistry;

    @Resource
    private ScriptRegistry scriptRegistry;

    @Resource
    private ScriptSourceService scriptSourceService;

    @Resource
    private ScriptRevisionService scriptRevisionService;

    @Resource
    private ScriptTestRunner scriptTestRunner;

    @Resource
    private SubscriptionService subscriptionService;

    @Resource
    private FavoriteService favoriteService;

    @Resource
    private TasteProfileService tasteProfileService;

    @Resource
    private DiscoveryService discoveryService;

    @PostMapping("/call")
    public BaseResponse<Object> call(@RequestBody ToolCallRequest request,
                                     @RequestHeader(value = "X-Internal-Token", required = false)
                                     String internalToken,
                                     @RequestHeader(value = "X-User-Id", required = false)
                                     String userIdHeader,
                                     @RequestHeader(value = "X-Trace-Id", required = false)
                                     String traceId) {
        checkInternalToken(internalToken);
        long userId = parseUserId(userIdHeader);
        Map<String, Object> payload = request.payload() == null ? Map.of() : request.payload();
        try {
            return ResultUtils.success(dispatch(request.tool(), payload, userId));
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("tool http call failed, tool={}, userId={}, traceId={}",
                    request.tool(), userId, traceId, e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "工具调用失败");
        }
    }

    private Object dispatch(String tool, Map<String, Object> payload, long userId) {
        return switch (tool == null ? "" : tool) {
            case "searchByType" -> searchByType(payload, userId);
            case "listSources" -> searchFacade.listSources(
                    requireText(payload, "searchType"), context(userId));
            case "listScripts" -> listScripts(userId);
            case "reloadScript" -> reloadScript(requireText(payload, "name"), userId);
            case "listSubscriptions" -> subscriptionService.listMine(userId);
            case "addSubscription" -> addSubscription(payload, userId);
            case "removeSubscription" -> subscriptionService.removeSubscription(
                    requireNumber(payload, "id"), userId);
            case "clearTasteProfile" -> tasteProfileService.clearMyProfile(userId);
            case "getTasteProfile" -> tasteProfileService.getMyProfile(userId);
            case "addFavorite" -> addFavorite(payload, userId);
            case "saveCandidates" -> saveCandidates(payload, userId);
            case "discoverNewContent" -> discoverNewContent(payload, userId);
            case "diagnoseScriptSource" -> diagnoseScriptSource(payload);
            case "testScript" -> testScript(payload);
            case "publishScript" -> publishScript(payload, userId);
            case "disableScript" -> disableScript(payload, userId);
            case "health" -> Map.of("status", "UP");
            default -> throw new BusinessException(ErrorCode.PARAMS_ERROR, "未知工具: " + tool);
        };
    }

    private Object searchByType(Map<String, Object> payload, long userId) {
        com.elaina.search.model.dto.search.SearchRequest request =
                new com.elaina.search.model.dto.search.SearchRequest();
        request.setSearchText(requireText(payload, "keyword"));
        request.setType(requireText(payload, "searchType"));
        request.setCurrent(Math.max(1L, number(payload, "page", 1L)));
        request.setPageSize(Math.min(20L, Math.max(1L, number(payload, "pageSize", 20L))));
        return searchFacade.searchByType(request, context(userId));
    }

    private List<Map<String, Object>> listScripts(long userId) {
        return scriptRegistry.getAccessibleDefinitions(context(userId)).stream().map(definition -> {
            ScriptMeta meta = definition.meta();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", meta.getName());
            item.put("searchType", meta.getSearchType());
            item.put("displayName", meta.getDisplayName());
            item.put("requiresAuth", meta.isRequiresAuth());
            item.put("failureCount", scriptRegistry.failureCount(meta.getName()));
            return item;
        }).toList();
    }

    private Object reloadScript(String name, long userId) {
        boolean allowed = scriptRegistry.getAccessibleDefinitions(context(userId)).stream()
                .anyMatch(definition -> name.equals(definition.meta().getName()));
        if (!allowed) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权重载该脚本");
        }
        scriptRegistry.reload();
        return Map.of("reloaded", List.of(name));
    }

    private Object addSubscription(Map<String, Object> payload, long userId) {
        SubscriptionAddRequest request = new SubscriptionAddRequest();
        request.setSearchType(requireText(payload, "searchType"));
        request.setKeyword(requireText(payload, "keyword"));
        return subscriptionService.addSubscription(request, userId);
    }

    private Object discoverNewContent(Map<String, Object> payload, long userId) {
        String hint = text(payload, "keywordHint");
        List<String> keywords;
        if (hint != null && !hint.isBlank()) {
            keywords = List.of(hint.trim());
        } else {
            keywords = tasteProfileService.getMyProfile(userId).getKeywords().stream()
                    .limit(3)
                    .map(com.elaina.search.model.vo.personal.TasteProfileVO.KeywordWeight::getKeyword)
                    .toList();
        }
        if (keywords.isEmpty()) {
            return Map.of("keywords", List.of(), "blocks", List.of(),
                    "message", "口味画像为空，请提供关键词");
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (String type : List.of("illustration", "album")) {
            TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
            if (dataSource == null) {
                continue;
            }
            List<DiscoveryItem> candidates = new ArrayList<>();
            List<Object> items = new ArrayList<>();
            for (String keyword : keywords) {
                try {
                    for (Object raw : dataSource.doSearch(keyword, 1, 5,
                            SearchContext.of(userId)).getRecords()) {
                        if (!(raw instanceof GalleryItem gallery)) {
                            continue;
                        }
                        String key = FavoriteKeyUtils.extract(gallery);
                        if (key == null || key.isBlank()) {
                            continue;
                        }
                        items.add(gallery);
                        DiscoveryItem candidate = new DiscoveryItem();
                        candidate.setSearchType(type);
                        candidate.setContentKey(key);
                        candidate.setTitle(gallery.getTitle());
                        candidate.setCoverUrl(gallery.getThumbUrl());
                        candidate.setDetailUrl(gallery.getUrl());
                        candidate.setSource(gallery.getSourceName());
                        candidate.setTagsJson(JsonUtils.toJson(
                                gallery.getTags() == null ? List.of() : gallery.getTags()));
                        candidates.add(candidate);
                    }
                } catch (RuntimeException e) {
                    log.warn("discover source failed, type={}, reason={}", type, e.getMessage());
                }
            }
            if (!candidates.isEmpty()) {
                discoveryService.saveCandidates(userId, candidates, keywords.get(0));
                blocks.add(Map.of("type", type, "items", items));
            }
        }
        return Map.of("keywords", keywords, "blocks", blocks);
    }

    private Object diagnoseScriptSource(Map<String, Object> payload) {
        String name = requireText(payload, "scriptName");
        ScriptDefinition definition = scriptRegistry.getDefinition(name);
        if (definition == null) {
            return Map.of("scriptName", name, "available", false, "message", "脚本未注册");
        }
        ScriptSource source = scriptSourceService.getByName(name);
        ScriptRevision latest = source != null && source.getActiveRevisionId() != null
                ? scriptRevisionService.getById(source.getActiveRevisionId()) : null;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scriptName", name);
        result.put("available", true);
        result.put("failureCount", scriptRegistry.failureCount(name));
        result.put("status", source == null ? "UNKNOWN" : source.getStatus());
        result.put("requiresAuth", definition.meta().isRequiresAuth());
        result.put("testStatus", latest == null ? null : latest.getTestStatus());
        result.put("qualityStatus", latest == null ? null : latest.getQualityStatus());
        result.put("message", "脚本可用；失败次数过高时检查源站结构和 allowedHosts");
        return result;
    }

    private long requireNumber(Map<String, Object> payload, String key) {
        Long value = numberOrNull(payload, key);
        if (value == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "缺少参数: " + key);
        }
        return value;
    }

    private Object addFavorite(Map<String, Object> payload, long userId) {
        FavoriteAddRequest request = JsonUtils.fromJson(JsonUtils.toJson(payload),
                FavoriteAddRequest.class);
        return favoriteService.addFavorite(request, userId);
    }

    private Object saveCandidates(Map<String, Object> payload, long userId) {
        Object raw = payload.get("candidates");
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "候选列表不能为空");
        }
        List<DiscoveryItem> items = JsonUtils.fromJson(JsonUtils.toJson(list),
                new TypeReference<List<DiscoveryItem>>() { });
        return discoveryService.saveCandidates(userId, items,
                String.valueOf(payload.getOrDefault("keyword", "")));
    }

    private Object testScript(Map<String, Object> payload) {
        String name = requireText(payload, "scriptName");
        String content = requireText(payload, "content");
        String keyword = requireText(payload, "keyword");
        ScriptMeta meta = ScriptMetaParser.parse(content);
        if (meta == null || meta.getSearchType() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "脚本缺少元数据");
        }
        TestExecution execution = scriptTestRunner.execute(name, content, keyword);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", execution.success());
        result.put("status", execution.success() ? "SUCCEEDED" : "FAILED");
        result.put("message", execution.error() == null ? "" : execution.error());
        result.put("samples", execution.result() == null
                ? List.of() : List.of(execution.result()));
        return result;
    }

    private Object publishScript(Map<String, Object> payload, long userId) {
        String name = requireText(payload, "name");
        String content = requireText(payload, "content");
        String visibility = text(payload, "visibility");
        boolean admin = Boolean.TRUE.equals(payload.get("admin"));
        ScriptRevision revision = revision(payload, name, content, userId, admin);
        if (admin) {
            // 管理员审核通过时修订属于作者，覆盖前把归属对齐到已有源，避免误改他人归属
            ScriptSource existing = scriptSourceService.getByName(name);
            if (existing != null) {
                revision.setOwnerUserId(existing.getOwnerUserId());
            }
        }
        ScriptVisibilityEnum target = ScriptVisibilityEnum.getEnumByValue(visibility);
        ScriptSource source = scriptSourceService.applyRevision(
                revision, target == null ? ScriptVisibilityEnum.PRIVATE : target);
        scriptRegistry.reload();
        return Map.of("published", true, "name", source.getScriptName());
    }

    private Object disableScript(Map<String, Object> payload, long userId) {
        String name = requireText(payload, "name");
        boolean admin = Boolean.TRUE.equals(payload.get("admin"));
        ScriptSource source = scriptSourceService.getByName(name);
        if (source == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        }
        if (!admin && !Objects.equals(source.getOwnerUserId(), userId)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "只能停用自己的脚本源");
        }
        boolean disabled = scriptSourceService.disable(source.getId());
        scriptRegistry.reload();
        return Map.of("disabled", disabled);
    }

    private ScriptRevision revision(Map<String, Object> payload, String name, String content,
                                    long userId, boolean admin) {
        Long revisionId = numberOrNull(payload, "revisionId");
        ScriptRevision revision = revisionId == null ? null : scriptRevisionService.getById(revisionId);
        if (revision == null) {
            revision = new ScriptRevision();
            revision.setTaskId(numberOrNull(payload, "taskId"));
            revision.setScriptName(name);
            revision.setOwnerUserId(userId);
            revision.setContent(content);
        } else if (!admin && !Objects.equals(revision.getOwnerUserId(), userId)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "只能发布自己的脚本修订");
        }
        return revision;
    }

    private SearchContext context(long userId) {
        return userId <= 0 ? SearchContext.anonymous() : SearchContext.of(userId, false);
    }

    private void checkInternalToken(String token) {
        String expected = aiPyProperties.getInternalToken();
        if (expected == null || expected.isBlank() || !expected.equals(token)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "内部令牌无效");
        }
    }

    private long parseUserId(String header) {
        if (header == null || header.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(header);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户标识非法");
        }
    }

    private String requireText(Map<String, Object> payload, String key) {
        String value = text(payload, key);
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "缺少参数: " + key);
        }
        return value;
    }

    private String text(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private long number(Map<String, Object> payload, String key, long fallback) {
        Long value = numberOrNull(payload, key);
        return value == null ? fallback : value;
    }

    private Long numberOrNull(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public record ToolCallRequest(String tool, Map<String, Object> payload) {
    }
}
