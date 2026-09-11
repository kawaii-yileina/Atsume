package com.elaina.search.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.SearchContext;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.script.ScriptDefinition;
import com.elaina.search.script.ScriptRegistry;
import com.elaina.search.service.PostService;
import com.elaina.search.service.TasteProfileService;
import com.elaina.search.service.UserService;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 智能体工具集（@Tool）：AI 权限的具象化边界
 * <p>安全约束：工具内强制类型白名单（注册表校验）+ 敏感词 DFA 脱敏 + 分页上限；
 * AI 无法通过任何工具触及注册表之外的执行能力。</p>
 *
 * <p>会话传递：@ToolMemoryId 由 LangChain4j 注入（流式模式下工具执行在异步线程，
 * 不能用 ThreadLocal）。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class SearchTools {

    private final DataSourceRegistry dataSourceRegistry;

    private final SensitiveWordManager sensitiveWordManager;

    private final AgentResultCache agentResultCache;

    private final PostService postService;

    private final UserService userService;

    private final ScriptRegistry scriptRegistry;

    private final TasteProfileService tasteProfileService;

    @Tool("列出当前可用的数据源类型及能力说明，搜索前必须先调用本工具")
    public String listCapabilities(@ToolMemoryId String sessionId) {
        Map<String, String> capabilities = new LinkedHashMap<>();
        // 类型键统一取自 SearchTypeEnum（约定字符串的唯一事实来源，禁止硬编码）
        capabilities.put(SearchTypeEnum.POST.getValue(), "站内帖子全文检索（Elasticsearch），适合教程/经验/话题");
        capabilities.put(SearchTypeEnum.USER.getValue(), "站内用户昵称模糊搜索，适合找人");
        capabilities.put(SearchTypeEnum.PICTURE.getValue(), "必应图片实时搜索，适合看单张图片");
        capabilities.put(SearchTypeEnum.WEB.getValue(), "必应/百度/搜狗网页结果聚合，适合查资料/追外站内容");
        capabilities.put(SearchTypeEnum.ILLUSTRATION.getValue(), "插画脚本多源（Yande.re 标签 API + Pixiv），适合找动漫/游戏角色插画；"
                + "Yande.re 关键词用英文角色名；Pixiv 可能需要用户登录 Cookie，用户拒绝提供时改用 Yande.re");
        capabilities.put(SearchTypeEnum.ALBUM.getValue(), "Cosplay 图集专栏（封面+标题卡片，点开按上传顺序浏览整组图片/视频），"
                + "适合找 cosplay/写真专栏，关键词用角色名或人物名（如 rem、elaina）");
        // 动态过滤：仅列出注册表真实注册的类型（未来新增数据源自动出现）
        List<String> registered = dataSourceRegistry.getRegisteredTypes();
        return capabilities.entrySet().stream()
                .filter(e -> registered.contains(e.getKey()))
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining("\n"));
    }

    @Tool("按数据源类型执行搜索，返回精简结果列表；type 必须来自 listCapabilities 返回的类型")
    public String executeSearchPlan(@ToolMemoryId String sessionId,
                                   @P("数据源类型") String type,
                                   @P("搜索关键词") String keyword,
                                   @P("页码，从 1 开始") int page) {
        // 1. 类型白名单：注册表双重校验
        if (!dataSourceRegistry.isRegistered(type)) {
            return "类型不可用: " + type;
        }
        // 2. 关键词清洗：脱敏 + 长度收敛
        String searchText = sensitiveWordManager.desensitize(StringUtils.trimToEmpty(keyword));
        if (searchText.isEmpty() || searchText.length() > 60) {
            return "关键词无效";
        }
        int safePage = Math.max(page, 1);
        int pageSize = 10;

        try {
            // 会话 → 用户上下文（显式传递，流式工具在异步线程，不用 ThreadLocal）
            Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
            SearchContext context = SearchContext.of(userId);
            IPage<?> resultPage = doRoute(type, searchText, safePage, pageSize, context);
            List<?> items = resultPage.getRecords() == null ? List.of() : resultPage.getRecords();
            // 空结果也入缓存：前端需要展示该源的空态
            log.debug("agent tool append, sessionId={}, type={}, items={}", sessionId, type, items.size());
            agentResultCache.append(sessionId, new AgentChatResponse.ResultBlock(type, items));
            // 口味画像沉淀（旁路增强，失败静默）：搜索关键词是核心偏好信号
            tasteProfileService.recordSearchKeyword(userId, searchText);
            // 给 LLM 的是精简摘要，完整数据经缓存直达前端
            return "共 " + items.size() + " 条结果（已展示给用户），请用一句话概括这些结果";
        } catch (Exception e) {
            log.warn("agent tool search failed, type={}", type, e);
            return "该数据源暂时不可用，已降级为空结果";
        }
    }

    /**
     * 统一路由：帖子/用户走服务域（可拿到 VO），其余走注册器适配器（依赖倒置，不感知具体实现）
     */
    private IPage<?> doRoute(String type, String searchText, int page, int pageSize, SearchContext context) {
        return switch (type) {
            case "post" -> {
                PostQueryRequest queryRequest = new PostQueryRequest();
                queryRequest.setSearchText(searchText);
                queryRequest.setCurrent(page);
                queryRequest.setPageSize(pageSize);
                yield postService.getPostVOPage(postService.searchFromEs(queryRequest));
            }
            case "user" -> {
                UserQueryRequest queryRequest = new UserQueryRequest();
                queryRequest.setUserName(searchText);
                queryRequest.setCurrent(page);
                queryRequest.setPageSize(pageSize);
                yield userService.getUserVOPage(userService.pageUsers(queryRequest, null));
            }
            default -> {
                TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
                yield dataSource.doSearch(searchText, page, pageSize, context);
            }
        };
    }

    @Tool("列出脚本化数据源（插件源）的名称、能力与健康状况；需要诊断某个脚本源时先从本工具结果里取脚本名")
    public String listScriptSources(@ToolMemoryId String sessionId) {
        // 仅列出对当前用户可见的脚本源（私有源不泄露给他人）
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        List<ScriptDefinition> definitions = scriptRegistry.getAccessibleDefinitions(SearchContext.of(userId));
        if (definitions.isEmpty()) {
            return "当前没有装载任何脚本数据源";
        }
        return definitions.stream()
                .map(def -> {
                    int failures = scriptRegistry.failureCount(def.meta().getName());
                    String health = failures == 0 ? "健康" : failures < 3 ? "波动（最近失败 " + failures + " 次）"
                            : "异常（连续失败 " + failures + " 次，建议用 diagnoseSource 诊断）";
                    return "- " + def.meta().getName() + "（" + def.meta().getDisplayName() + "）"
                            + " type=" + def.meta().getSearchType()
                            + (def.meta().isRequiresAuth() ? " [需要用户登录凭据，用户拒绝提供时请换用其他源]" : "")
                            + " 状态=" + health
                            + "｜" + def.meta().getDescription();
                })
                .collect(Collectors.joining("\n"));
    }

    @Tool("热重载脚本数据源：重新装载全部插件脚本。仅在脚本文件已被修复/更新后调用，不要连续重复调用")
    public String reloadScriptSources(@ToolMemoryId String sessionId) {
        try {
            scriptRegistry.reload();
            List<String> names = scriptRegistry.getDefinitions().stream()
                    .map(def -> def.meta().getName())
                    .toList();
            return "热重载完成，当前装载脚本：" + String.join(", ", names)
                    + "；可再用 diagnoseSource 确认目标源是否恢复";
        } catch (Exception e) {
            log.warn("agent reload script sources failed", e);
            return "热重载失败：" + e.getMessage();
        }
    }

    @Tool("诊断脚本数据源健康状态：返回失败计数与处置建议；源连续失败时调用本工具并向用户说明原因")
    public String diagnoseSource(@ToolMemoryId String sessionId,
                                 @P("脚本名，来自 listScriptSources") String scriptName) {
        ScriptDefinition definition = scriptRegistry.getDefinition(StringUtils.trimToEmpty(scriptName));
        if (definition == null) {
            return "脚本不存在: " + scriptName + "（可用脚本见 listScriptSources）";
        }
        int failures = scriptRegistry.failureCount(definition.meta().getName());
        StringBuilder report = new StringBuilder();
        report.append("脚本 ").append(definition.meta().getName())
                .append("（").append(definition.meta().getDisplayName()).append("）诊断：\n");
        report.append("- 连续失败次数：").append(failures).append("\n");
        if (failures == 0) {
            report.append("- 状态：健康，可直接使用 executeSearchPlan 搜索");
        } else if (failures < 3) {
            report.append("- 状态：偶发波动，可重试一次；若再次失败请如实告知用户该源暂不可用");
        } else {
            report.append("- 状态：持续异常，常见原因：站点改版导致脚本失效、目标站点网络不可达。\n");
            report.append("- 处置建议：告知用户该源暂时不可用并推荐其他可用源；");
            report.append("管理员可执行脚本热重载（POST /api/script/reload）尝试恢复，");
            report.append("若为站点改版需要更新脚本代码后 reload");
        }
        return report.toString();
    }
}
