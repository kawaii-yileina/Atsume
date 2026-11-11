package com.elaina.search.controller;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.datasource.web.WebEngineRegistry;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.manager.SearchResultProcessor;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 网页搜索结果接口（公开，多引擎聚合爬取）
 * <p>经由 DataSourceRegistry 抽象取数据源，控制器不感知具体实现类（依赖倒置）。</p>
 *
 * @author elaina
 */
@RestController
@RequestMapping("/web")
@RequiredArgsConstructor
@Slf4j
public class WebSearchController {

    private final DataSourceRegistry dataSourceRegistry;

    private final WebEngineRegistry webEngineRegistry;

    private final RateLimiterManager rateLimiterManager;

    private final SensitiveWordManager sensitiveWordManager;

    private final SearchResultProcessor searchResultProcessor;

    /**
     * 网页结果分页搜索（爬虫类接口，限流 1 QPS/IP）
     */
    @GetMapping("/search/page")
    public BaseResponse<IPage<WebResult>> searchWeb(@RequestParam("searchText") String searchText,
                                                    @RequestParam(defaultValue = "1") long current,
                                                    @RequestParam(defaultValue = "10") long pageSize,
                                                    HttpServletRequest request) {
        ThrowUtils.throwIf(searchText == null || searchText.isBlank() || searchText.length() > 100,
                ErrorCode.PARAMS_ERROR, "搜索词不合法");
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "web-search");
        TypedDataSource<WebResult> dataSource =
                dataSourceRegistry.getDataSourceByType(SearchTypeEnum.WEB.getValue());
        String keyword = sensitiveWordManager.desensitize(searchText.trim());
        long safePageSize = Math.min(Math.max(pageSize, 1), 20);
        long safePage = Math.max(current, 1);
        IPage<WebResult> page;
        try {
            page = dataSource.doSearch(keyword, safePage, safePageSize);
        } catch (RuntimeException e) {
            // 单源异常降级为空页，交给前端展示可重试状态
            log.warn("web search failed, reason={}", e.getClass().getSimpleName());
            page = new Page<>(safePage, safePageSize);
        }
        // 质量处理（A4.2）：跨引擎去重 + 死链过滤
        List<WebResult> raw = page.getRecords() == null ? List.of() : page.getRecords();
        page.setRecords(searchResultProcessor.process(SearchTypeEnum.WEB.getValue(), raw));
        return ResultUtils.success(page);
    }

    /**
     * 已注册引擎清单（前端来源 Tag 与管理页展示用）
     */
    @GetMapping("/engines")
    public BaseResponse<List<Map<String, String>>> listEngines() {
        List<Map<String, String>> engines = webEngineRegistry.getEngines().stream()
                .map(engine -> Map.of("engine", engine.engine()))
                .toList();
        return ResultUtils.success(engines);
    }
}
