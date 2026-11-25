package com.elaina.search.controller.search;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.datasource.SourceOption;
import com.elaina.search.manager.SearchFacade;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchRequest;
import com.elaina.search.model.vo.search.SearchVO;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.personal.SearchHistoryService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 聚合搜索接口。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search")
@Slf4j
@RequiredArgsConstructor
public class SearchController {

    private final SearchFacade searchFacade;

    private final FavoriteService favoriteService;

    private final SearchHistoryService searchHistoryService;

    /**
     * 全源聚合搜索（网页/图片并发聚合，单源降级）。
     */
    @PostMapping("/all")
    public BaseResponse<SearchVO> searchAll(@RequestBody @Valid SearchRequest searchRequest) {
        recordHistory(searchRequest);
        CaptchaChallengeCollector challenges = new CaptchaChallengeCollector();
        SearchVO vo = searchFacade.searchAll(searchRequest,
                SearchContext.withChallenges(challenges));
        vo.setChallenges(challenges.snapshot());
        favoriteService.fillFavoritedKeys(vo);
        return ResultUtils.success(vo);
    }

    /**
     * 分类深度搜索（web/picture 类涉实时爬虫）。
     */
    @PostMapping("/type")
    public BaseResponse<SearchVO> searchByType(@RequestBody @Valid SearchRequest searchRequest) {
        recordHistory(searchRequest);
        CaptchaChallengeCollector challenges = new CaptchaChallengeCollector();
        SearchVO vo = searchFacade.searchByType(searchRequest,
                SearchContext.withChallenges(challenges));
        vo.setChallenges(challenges.snapshot());
        favoriteService.fillFavoritedKeys(vo);
        return ResultUtils.success(vo);
    }

    /**
     * 列出某类型下的可选来源（搜索源筛选用，如 illustration/album 下的脚本源）。
     */
    @GetMapping("/sources")
    public BaseResponse<List<SourceOption>> listSources(@RequestParam("type") String type) {
        return ResultUtils.success(searchFacade.listSources(type));
    }

    /**
     * 记录搜索历史（需求 R10）：只在第 1 页记录，翻页不重复写。
     */
    private void recordHistory(SearchRequest searchRequest) {
        if (searchRequest.getCurrent() > 1) {
            return;
        }
        searchHistoryService.record(searchRequest.getSearchText());
    }
}
