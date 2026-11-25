package com.elaina.search.controller.personal;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.vo.search.HotKeywordVO;
import com.elaina.search.model.vo.search.SearchHistoryVO;
import com.elaina.search.service.personal.SearchHistoryService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 搜索历史与热词接口（需求 R10）。
 *
 * 桌面版单用户，历史就是本机历史。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/search")
@RequiredArgsConstructor
public class SearchHistoryController {

    private final SearchHistoryService searchHistoryService;

    /**
     * 本机搜索历史（按最近搜索时间倒序）。
     */
    @GetMapping("/history")
    public BaseResponse<List<SearchHistoryVO>> listHistory(@RequestParam(defaultValue = "10") int limit) {
        return ResultUtils.success(searchHistoryService.listMy(limit));
    }

    /**
     * 删除单条历史。
     */
    @DeleteMapping("/history/{id}")
    public BaseResponse<Boolean> removeHistory(@PathVariable("id") Long id) {
        return ResultUtils.success(searchHistoryService.remove(id));
    }

    /**
     * 清空全部搜索历史。
     */
    @DeleteMapping("/history")
    public BaseResponse<Integer> clearHistory() {
        return ResultUtils.success(searchHistoryService.clear());
    }

    /**
     * 热搜词（本机缓存）。
     */
    @GetMapping("/hot")
    public BaseResponse<List<HotKeywordVO>> listHot(@RequestParam(defaultValue = "8") int limit) {
        return ResultUtils.success(searchHistoryService.listHot(limit));
    }

    /**
     * 相关搜索词（从本机历史中按前缀匹配）。
     */
    @GetMapping("/suggest")
    public BaseResponse<List<HotKeywordVO>> listSuggestions(@RequestParam("q") String keyword,
                                                            @RequestParam(defaultValue = "6") int limit) {
        return ResultUtils.success(searchHistoryService.listSuggestions(keyword, limit));
    }
}
