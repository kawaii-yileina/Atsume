package com.elaina.search.manager;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.datasource.web.WebSearchDataSource;
import com.elaina.search.datasource.community.PostDataSource;
import com.elaina.search.datasource.community.UserDataSource;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.entity.content.Picture;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.model.vo.search.SearchQualityVO;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.model.vo.search.SourceHealthVO;
import com.elaina.search.model.vo.user.UserVO;
import com.elaina.search.quality.health.SourceHealthService;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.user.UserService;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 搜索门面（门面模式）：前端唯一搜索入口
 * 职责边界（SRP）：只做"并发编排 + 异常降级 + 结果聚合"，不包含任何数据源查询细节。
 *
 * 性能设计（编码要求 §3）：四类数据源 CompletableFuture 并发查询，聚合 RT ≈ 最慢单源；
 * 查询任务跑 searchQueryExecutor，爬虫类数据源内部自带 crawlExecutor 隔离，双池互不拖垮。
 * 单源超时/异常 → 该源降级为空集合，其余源结果正常返回（高可用 §2.1 失败隔离）。
 *
 * 质量处理（A4.2）：聚合完成后统一交给 SearchResultProcessor 做去重与死链过滤，
 * 并把过滤数量与降级来源放进 SearchQualityVO 返回给前端。
 *
 * @author elaina
 */
@Component
@Slf4j
public class SearchFacade {

    private final DataSourceRegistry dataSourceRegistry;

    private final PostDataSource postDataSource;

    private final UserDataSource userDataSource;

    private final WebSearchDataSource webSearchDataSource;

    private final SearchProperties searchProperties;

    private final SensitiveWordManager sensitiveWordManager;

    private final PostService postService;

    private final UserService userService;

    private final Executor searchQueryExecutor;

    private final SearchResultProcessor searchResultProcessor;

    private final SourceHealthService sourceHealthService;

    public SearchFacade(DataSourceRegistry dataSourceRegistry,
                        PostDataSource postDataSource,
                        UserDataSource userDataSource,
                        WebSearchDataSource webSearchDataSource,
                        SearchProperties searchProperties,
                        SensitiveWordManager sensitiveWordManager,
                        PostService postService,
                        UserService userService,
                        @Qualifier("searchQueryExecutor") Executor searchQueryExecutor,
                        SearchResultProcessor searchResultProcessor,
                        SourceHealthService sourceHealthService) {
        this.dataSourceRegistry = dataSourceRegistry;
        this.postDataSource = postDataSource;
        this.userDataSource = userDataSource;
        this.webSearchDataSource = webSearchDataSource;
        this.searchProperties = searchProperties;
        this.sensitiveWordManager = sensitiveWordManager;
        this.postService = postService;
        this.userService = userService;
        this.searchQueryExecutor = searchQueryExecutor;
        this.searchResultProcessor = searchResultProcessor;
        this.sourceHealthService = sourceHealthService;
    }

    /**
     * 全源聚合搜索：并发查"网页/帖子/用户/图片"四类数据源
     *
     * @param searchRequest 请求（type 为空）
     * @return 分区聚合结果
     */
    public SearchVO searchAll(SearchRequest searchRequest) {
        return searchAll(searchRequest, SearchContext.anonymous());
    }

    /**
     * 全源聚合搜索（带用户上下文）：脚本源按用户可见性过滤
     */
    public SearchVO searchAll(SearchRequest searchRequest, SearchContext context) {
        String searchText = sanitize(searchRequest.getSearchText());
        long pageSize = Math.min(searchRequest.getPageSize(), 20);
        long timeoutMillis = searchProperties.getAggregateTimeoutMillis();

        // ---- 任务一：网页结果（多引擎，内部分散在 crawl 池）----
        CompletableFuture<IPage<WebResult>> webTask =
                CompletableFuture.supplyAsync(
                        () -> webSearchDataSource.doSearch(searchText, 1,
                                searchProperties.getWebResultSize(), context),
                        searchQueryExecutor);

        // ---- 任务二：帖子（走 ES，查询池）----
        CompletableFuture<IPage<PostVO>> postTask = CompletableFuture.supplyAsync(() -> {
            PostQueryRequest queryRequest = new PostQueryRequest();
            queryRequest.setSearchText(searchText);
            queryRequest.setCurrent(1);
            queryRequest.setPageSize(pageSize);
            return postService.getPostVOPage(postService.searchFromEs(queryRequest));
        }, searchQueryExecutor);

        // ---- 任务三：用户（走 MySQL，查询池）----
        CompletableFuture<IPage<UserVO>> userTask = CompletableFuture.supplyAsync(() -> {
            UserQueryRequest queryRequest = new UserQueryRequest();
            queryRequest.setUserName(searchText);
            queryRequest.setCurrent(1);
            queryRequest.setPageSize(pageSize);
            return userService.getUserVOPage(userService.pageUsers(queryRequest, null));
        }, searchQueryExecutor);

        // ---- 任务四：图片（实时爬必应，图片数据源内部为慢 IO）----
        CompletableFuture<IPage<Picture>> pictureTask = CompletableFuture.supplyAsync(() -> {
            TypedDataSource<Picture> pictureDataSource =
                    dataSourceRegistry.getDataSourceByType(SearchTypeEnum.PICTURE.getValue());
            return pictureDataSource.doSearch(searchText, 1, searchProperties.getPicturePageSize(), context);
        }, searchQueryExecutor);

        // ---- 聚合：单源超时/异常一律降级空集合，不向外抛 ----
        IPage<WebResult> webPage = waitWithFallback(webTask, "web", timeoutMillis);
        IPage<PostVO> postPage = waitWithFallback(postTask, "post", timeoutMillis);
        IPage<UserVO> userPage = waitWithFallback(userTask, "user", timeoutMillis);
        IPage<Picture> picturePage = waitWithFallback(pictureTask, "picture", timeoutMillis);

        // ---- 质量处理：去重 + 死链过滤（单源清洗互不影响）----
        SearchResultProcessor.ProcessedResult<WebResult> web = searchResultProcessor
                .processWithStats(SearchTypeEnum.WEB.getValue(), webPage.getRecords());
        SearchResultProcessor.ProcessedResult<PostVO> post = searchResultProcessor
                .processWithStats(SearchTypeEnum.POST.getValue(), postPage.getRecords());
        SearchResultProcessor.ProcessedResult<UserVO> user = searchResultProcessor
                .processWithStats(SearchTypeEnum.USER.getValue(), userPage.getRecords());
        SearchResultProcessor.ProcessedResult<Picture> picture = searchResultProcessor
                .processWithStats(SearchTypeEnum.PICTURE.getValue(), picturePage.getRecords());

        SearchVO searchVO = new SearchVO();
        searchVO.setWebList(web.items());
        searchVO.setPostList(post.items());
        searchVO.setUserList(user.items());
        searchVO.setPictureList(picture.items());
        searchVO.setQuality(buildQuality(
                web.stats().getDuplicateRemoved() + post.stats().getDuplicateRemoved()
                        + user.stats().getDuplicateRemoved() + picture.stats().getDuplicateRemoved(),
                web.stats().getDeadLinkRemoved() + post.stats().getDeadLinkRemoved()
                        + user.stats().getDeadLinkRemoved() + picture.stats().getDeadLinkRemoved(),
                sourceHealthService.degradedSources(context)));
        return searchVO;
    }

    /**
     * 分类搜索：注册器按类型分发（无 if-else/instanceof，OCP 关键路径）
 * 新增数据源后本方法与 searchAll 无需任何修改即可支持新类型。
     */
    public SearchVO searchByType(SearchRequest searchRequest) {
        return searchByType(searchRequest, SearchContext.anonymous());
    }

    /**
     * 分类搜索（带用户上下文）：注册器按类型分发，脚本源按用户可见性过滤
     */
    public SearchVO searchByType(SearchRequest searchRequest, SearchContext context) {
        String type = searchRequest.getType();
        String searchText = sanitize(searchRequest.getSearchText());
        // 双重校验：类型必须在枚举与注册表中同时存在
        ThrowUtils.throwIf(!dataSourceRegistry.isRegistered(type),
                ErrorCode.PARAMS_ERROR, "搜索类型不合法");
        TypedDataSource<?> dataSource = dataSourceRegistry.getDataSourceByType(type);
        long pageSize = Math.min(searchRequest.getPageSize(), 20);
        IPage<?> page;
        try {
            page = dataSource.doSearch(searchText, searchRequest.getCurrent(), pageSize, context,
                    searchRequest.getSources(), searchRequest.getFilters());
        } catch (RuntimeException e) {
            // 单源异常只让本页为空，不让整个分类页 500
            log.warn("type search source failed, type={}, reason={}", type, e.getClass().getSimpleName());
            page = new Page<>(searchRequest.getCurrent(), pageSize);
        }

        List<?> rawRecords = page.getRecords() == null ? List.of() : page.getRecords();
        SearchResultProcessor.ProcessedResult<?> processed = searchResultProcessor.processWithStats(type, rawRecords);

        SearchVO searchVO = new SearchVO();
        searchVO.setDataList(processed.items());
        // 总数沿用数据源口径，不按本页过滤条数反复调整，避免翻页时总数跳动
        searchVO.setTotal(page.getTotal());
        searchVO.setQuality(buildQuality(processed.stats().getDuplicateRemoved(),
                processed.stats().getDeadLinkRemoved(),
                sourceHealthService.degradedSources(type, context)));
        return searchVO;
    }

    /**
     * 列出某类型下可选来源（搜索源筛选用）；无来源概念的类型返回空列表
     */
    public List<SourceOption> listSources(String type, SearchContext context) {
        ThrowUtils.throwIf(!dataSourceRegistry.isRegistered(type),
                ErrorCode.PARAMS_ERROR, "搜索类型不合法");
        return dataSourceRegistry.getDataSourceByType(type).listSources(context);
    }

    // ==================== 私有方法 ====================

    /**
     * 组装质量信息（去重/死链条数 + 降级来源）
     */
    private SearchQualityVO buildQuality(int duplicateRemoved, int deadLinkRemoved,
                                         List<SourceHealthVO> degradedSources) {
        return new SearchQualityVO(duplicateRemoved, deadLinkRemoved,
                degradedSources == null ? List.of() : degradedSources);
    }

    /**
     * 等待单源结果：超时/异常一律降级为空页并告警，绝不向外抛出
 * 超时后 cancel 未完成任务，防止线程池任务泄漏。
     */
    private <T> IPage<T> waitWithFallback(CompletableFuture<? extends IPage<T>> task,
                                          String source, long timeoutMillis) {
        try {
            IPage<T> page = task.get(timeoutMillis, TimeUnit.MILLISECONDS);
            return page == null ? new Page<>() : page;
        } catch (Exception e) {
            task.cancel(true);
            log.warn("search source degraded, source={}, reason={}", source, e.getClass().getSimpleName());
            return new Page<>();
        }
    }

    /**
     * 搜索词统一清洗：去空白 + 敏感词脱敏（入口唯一，防止绕过词库）
     */
    private String sanitize(String searchText) {
        ThrowUtils.throwIf(searchText == null || searchText.isBlank(),
                ErrorCode.PARAMS_ERROR, "搜索词不能为空");
        return sensitiveWordManager.desensitize(searchText.trim());
    }
}
