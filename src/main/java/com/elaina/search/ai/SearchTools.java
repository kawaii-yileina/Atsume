package com.elaina.search.ai;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.service.PostService;
import com.elaina.search.service.UserService;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 智能体工具集（@Tool）：AI 权限的具象化边界
 * <p>安全约束：工具内强制类型白名单（注册表校验）+ 敏感词 DFA 脱敏 + 分页上限；
 * AI 无法通过任何工具触及注册表之外的执行能力。</p>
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

    /**
     * 会话 id 通过 ThreadLocal 传递（工具无记忆上下文，由调用方在请求线程内设置）
     */
    private static final ThreadLocal<String> CURRENT_SESSION = new ThreadLocal<>();

    public static void bindSession(String sessionId) {
        CURRENT_SESSION.set(sessionId);
    }

    public static void clearSession() {
        CURRENT_SESSION.remove();
    }

    @Tool("列出当前可用的数据源类型及能力说明，搜索前必须先调用本工具")
    public String listCapabilities() {
        Map<String, String> capabilities = new LinkedHashMap<>();
        capabilities.put("post", "站内帖子全文检索（Elasticsearch），适合教程/经验/话题");
        capabilities.put("user", "站内用户昵称模糊搜索，适合找人");
        capabilities.put("picture", "必应图片实时搜索，适合看单张图片");
        capabilities.put("web", "必应/百度/搜狗网页结果聚合，适合查资料/追外站内容");
        // 动态过滤：仅列出注册表真实注册的类型（未来新增数据源自动出现）
        List<String> registered = dataSourceRegistry.getRegisteredTypes();
        return capabilities.entrySet().stream()
                .filter(e -> registered.contains(e.getKey()))
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining("\n"));
    }

    @Tool("按数据源类型执行搜索，返回精简结果列表；type 必须来自 listCapabilities 返回的类型")
    public String executeSearchPlan(@P("数据源类型") String type,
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

        String sessionId = CURRENT_SESSION.get();
        try {
            IPage<?> resultPage = doRoute(type, searchText, safePage, pageSize);
            List<?> items = resultPage.getRecords() == null ? List.of() : resultPage.getRecords();
            // 空结果也入缓存：前端需要展示该源的空态
            if (sessionId != null) {
                agentResultCache.append(sessionId, new AgentChatResponse.ResultBlock(type, items));
            }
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
    private IPage<?> doRoute(String type, String searchText, int page, int pageSize) {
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
                yield dataSource.doSearch(searchText, page, pageSize);
            }
        };
    }
}
