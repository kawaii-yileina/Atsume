package com.elaina.search.controller;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.manager.RateLimiterManager;
import com.elaina.search.model.vo.GalleryDetailVO;
import com.elaina.search.service.GalleryService;
import com.elaina.search.utils.NetUtils;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图集浏览接口（A2.3）：图集详情页的媒体列表
 *
 * @author elaina
 */
@RestController
@RequestMapping("/gallery")
@RequiredArgsConstructor
public class GalleryController {

    private final GalleryService galleryService;

    private final RateLimiterManager rateLimiterManager;

    /**
     * 图集详情（爬虫类接口，限流 1 QPS/IP；url 仅允许白名单站点）
     */
    @GetMapping("/detail")
    public BaseResponse<GalleryDetailVO> getGalleryDetail(@RequestParam("url") String url,
                                                          HttpServletRequest request) {
        rateLimiterManager.checkRate(NetUtils.getClientIp(request), "gallery-detail");
        return ResultUtils.success(galleryService.getGalleryDetail(url));
    }
}
