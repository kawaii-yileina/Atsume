package com.elaina.search.controller.discover;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.vo.discover.DiscoverAnimeFeedVO;
import com.elaina.search.model.vo.discover.DiscoverArchiveFeedVO;
import com.elaina.search.model.vo.discover.DiscoverDramaFeedVO;
import com.elaina.search.service.discover.DiscoverService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 发现页接口：放送表、本季热门、往季番剧、影视最近更新和继续观看。
 *
 * 读取走本地缓存，刷新才会真正访问外部接口，避免每次进页面都等待网络。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/discover")
@RequiredArgsConstructor
public class DiscoverController {

    private final DiscoverService discoverService;

    /**
     * 番剧发现页。缓存过期时返回旧数据并标记 stale，不阻塞等待刷新。
     */
    @GetMapping("/anime")
    public BaseResponse<DiscoverAnimeFeedVO> anime() {
        return ResultUtils.success(discoverService.animeFeed());
    }

    /**
     * 手动刷新。失败保留旧缓存，并把原因返回给前端。
     */
    @PostMapping("/refresh")
    public BaseResponse<DiscoverAnimeFeedVO> refresh() {
        return ResultUtils.success(discoverService.refreshAnime());
    }

    /**
     * 影视最近更新。前端切到影视页签时才请求，避免拖慢番剧首屏。
     */
    @GetMapping("/drama")
    public BaseResponse<DiscoverDramaFeedVO> drama() {
        return ResultUtils.success(discoverService.dramaFeed());
    }

    /**
     * 手动刷新影视最近更新。与番剧刷新分开，互不影响。
     */
    @PostMapping("/drama/refresh")
    public BaseResponse<DiscoverDramaFeedVO> refreshDrama() {
        return ResultUtils.success(discoverService.refreshDrama());
    }

    /**
     * 往季番剧。years 可以重复传或逗号分隔，例如 `?years=2024,2025`。
     *
     * 不传年份时返回上一年，保证前端首次切到往季页签就有内容。
     */
    @GetMapping("/archive")
    public BaseResponse<DiscoverArchiveFeedVO> archive(
            @RequestParam(name = "years", required = false) List<Integer> years,
            @RequestParam(name = "pages", defaultValue = "0") int pages) {
        return ResultUtils.success(discoverService.archiveFeed(years, pages));
    }

    /**
     * 强制刷新所选年份。与放送表、影视的刷新分开，互不影响。
     */
    @PostMapping("/archive/refresh")
    public BaseResponse<DiscoverArchiveFeedVO> refreshArchive(
            @RequestParam(name = "years", required = false) List<Integer> years,
            @RequestParam(name = "pages", defaultValue = "0") int pages) {
        return ResultUtils.success(discoverService.refreshArchive(years, pages));
    }
}
