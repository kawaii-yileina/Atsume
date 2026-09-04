package com.elaina.search.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.entity.Picture;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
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
public class PictureController {

    private final DataSourceRegistry dataSourceRegistry;

    private final RateLimiterManager rateLimiterManager;

    private final SensitiveWordManager sensitiveWordManager;

    /**
     * 图片分页搜索（爬虫类接口，限流 1 QPS/IP）
     */
    @GetMapping("/search/page")
    public BaseResponse<IPage<Picture>> searchPictures(@RequestParam("searchText") String searchText,
                                                       @RequestParam(defaultValue = "1") long current,
                                                       @RequestParam(defaultValue = "10") long pageSize,
                                                       HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "picture-search");
        TypedDataSource<Picture> dataSource = dataSourceRegistry.getDataSourceByType("picture");
        String keyword = sensitiveWordManager.desensitize(searchText.trim());
        long safePageSize = Math.min(Math.max(pageSize, 1), 20);
        return ResultUtils.success(dataSource.doSearch(keyword, Math.max(current, 1), safePageSize));
    }
}
