package com.elaina.search.controller.content;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.content.GalleryDetailVO;
import com.elaina.search.service.content.GalleryService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图集浏览接口（A2.3）：图集详情页的媒体列表。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/gallery")
@RequiredArgsConstructor
public class GalleryController {

    private final GalleryService galleryService;

    @GetMapping("/detail")
    public BaseResponse<GalleryDetailVO> getGalleryDetail(@RequestParam("url") String url) {
        return ResultUtils.success(galleryService.getGalleryDetail(url, SearchContext.empty()));
    }
}
