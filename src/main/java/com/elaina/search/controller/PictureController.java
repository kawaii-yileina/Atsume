package com.elaina.search.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.manager.SearchResultProcessor;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.entity.Picture;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.NetUtils;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图片搜索接口（公开，实时爬取）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/picture")
@RequiredArgsConstructor
@Slf4j
public class PictureController {

    private final DataSourceRegistry dataSourceRegistry;

    private final RateLimiterManager rateLimiterManager;

    private final SensitiveWordManager sensitiveWordManager;

    private final SearchResultProcessor searchResultProcessor;

    /**
     * 图片分页搜索（爬虫类接口，限流 1 QPS/IP）
     */
    @GetMapping("/search/page")
    public BaseResponse<IPage<Picture>> searchPictures(@RequestParam("searchText") String searchText,
                                                       @RequestParam(defaultValue = "1") long current,
                                                       @RequestParam(defaultValue = "10") long pageSize,
                                                       HttpServletRequest request) {
        ThrowUtils.throwIf(searchText == null || searchText.isBlank() || searchText.length() > 100,
                ErrorCode.PARAMS_ERROR, "搜索词不合法");
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "picture-search");
        TypedDataSource<Picture> dataSource =
                dataSourceRegistry.getDataSourceByType(SearchTypeEnum.PICTURE.getValue());
        String keyword = sensitiveWordManager.desensitize(searchText.trim());
        long safePageSize = Math.min(Math.max(pageSize, 1), 20);
        long safePage = Math.max(current, 1);
        IPage<Picture> page;
        try {
            page = dataSource.doSearch(keyword, safePage, safePageSize);
        } catch (RuntimeException e) {
            // 单源异常降级为空页，交给前端展示可重试状态
            log.warn("picture search failed, reason={}", e.getClass().getSimpleName());
            page = new Page<>(safePage, safePageSize);
        }
        // 质量处理（A4.2）：按图片地址去重、丢弃无效地址
        List<Picture> raw = page.getRecords() == null ? List.of() : page.getRecords();
        page.setRecords(searchResultProcessor.process(SearchTypeEnum.PICTURE.getValue(), raw));
        return ResultUtils.success(page);
    }
}
