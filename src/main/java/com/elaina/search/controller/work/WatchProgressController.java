package com.elaina.search.controller.work;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.PageRequest;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.personal.WatchProgressSaveRequest;
import com.elaina.search.model.vo.work.WatchProgressVO;
import com.elaina.search.service.personal.WatchProgressService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 观看进度与观看历史：记住番剧/连续剧/小说/漫画看到哪一集、第几秒。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/work/progress")
@RequiredArgsConstructor
public class WatchProgressController {

    private final WatchProgressService watchProgressService;

    @PutMapping
    public BaseResponse<Boolean> save(@RequestBody WatchProgressSaveRequest body) {
        watchProgressService.save(body);
        return ResultUtils.success(true);
    }

    @GetMapping
    public BaseResponse<WatchProgressVO> get(@RequestParam String contentType,
                                             @RequestParam String contentKey) {
        return ResultUtils.success(watchProgressService.get(contentType, contentKey));
    }

    @GetMapping("/list")
    public BaseResponse<IPage<WatchProgressVO>> list(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String category) {
        return ResultUtils.success(watchProgressService.page(
                category, Math.max(current, 1),
                Math.min(pageSize, PageRequest.MAX_PAGE_SIZE)));
    }

    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> delete(@PathVariable long id) {
        return ResultUtils.success(watchProgressService.delete(id));
    }
}
