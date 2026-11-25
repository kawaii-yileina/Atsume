package com.elaina.search.controller.personal;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.PageRequest;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.dto.favorite.FavoriteStatusRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.personal.FavoriteItemVO;
import com.elaina.search.service.personal.FavoriteService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 跨源收藏接口。
 *
 * 桌面版单用户，收藏就是本机收藏。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/favorite")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    /**
     * 收藏（跨源统一模型，幂等）。
     */
    @PostMapping("/add")
    public BaseResponse<Long> addFavorite(@RequestBody @Valid FavoriteAddRequest addRequest) {
        return ResultUtils.success(favoriteService.addFavorite(addRequest));
    }

    /**
     * 按指定状态收藏：想看 / 在看 / 看过。
     *
     * 与 `/add` 的区别是状态一定覆盖已有记录，供详情页的收藏菜单使用。
     */
    @PostMapping("/collect")
    public BaseResponse<Long> collect(@RequestBody @Valid FavoriteAddRequest addRequest,
                                      @RequestParam String status) {
        return ResultUtils.success(favoriteService.collectFavorite(addRequest, status));
    }

    /**
     * 取消收藏。
     */
    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> removeFavorite(@PathVariable long id) {
        return ResultUtils.success(favoriteService.removeFavorite(id));
    }

    /**
     * 按类型 + 内容键取消收藏：详情页和收藏菜单不一定持有记录 id。
     */
    @DeleteMapping("/my")
    public BaseResponse<Boolean> removeFavoriteByKey(@RequestParam String contentType,
                                                     @RequestParam String contentKey) {
        return ResultUtils.success(favoriteService.removeFavoriteByKey(contentType, contentKey));
    }

    /**
     * 修改收藏状态。
     */
    @PutMapping("/status")
    public BaseResponse<Boolean> updateStatus(@RequestBody @Valid FavoriteStatusRequest body) {
        return ResultUtils.success(favoriteService.updateStatus(body));
    }

    /**
     * 查询单条收藏：详情页收藏菜单用它回显当前状态；未收藏返回 null。
     */
    @GetMapping("/status")
    public BaseResponse<FavoriteItemVO> findFavorite(@RequestParam String contentType,
                                                     @RequestParam String contentKey) {
        return ResultUtils.success(favoriteService.findFavorite(contentType, contentKey));
    }

    /**
     * 我的收藏分页（可按内容分类、内容类型、收藏状态过滤）。
     */
    @GetMapping("/my/list")
    public BaseResponse<IPage<FavoriteItemVO>> listMyFavorites(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String contentType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category) {
        ThrowUtils.throwIf(pageSize > PageRequest.MAX_PAGE_SIZE, ErrorCode.PARAMS_ERROR);
        IPage<FavoriteItem> page = favoriteService.listMyFavorites(
                contentType, status, category, Math.max(current, 1),
                Math.min(pageSize, PageRequest.MAX_PAGE_SIZE));
        return ResultUtils.success(page.convert(favoriteService::toVo));
    }

    /**
     * 是否已收藏（卡片回显状态）。
     */
    @GetMapping("/exists")
    public BaseResponse<Boolean> isFavorited(@RequestParam String contentType,
                                             @RequestParam String contentKey) {
        return ResultUtils.success(favoriteService.isFavorited(contentType, contentKey));
    }

    /**
     * 收藏开关：未收藏则收藏（true），已收藏则取消（false）。
     */
    @PostMapping("/toggle")
    public BaseResponse<Boolean> toggleFavorite(@RequestBody @Valid FavoriteAddRequest addRequest) {
        return ResultUtils.success(favoriteService.toggleFavorite(addRequest));
    }

    /**
     * 批量查询收藏状态：一次 IO 回显整页卡片（替代逐卡片 N+1 请求）。
     */
    @PostMapping("/exists/batch")
    public BaseResponse<List<String>> existsBatch(@RequestBody @Valid FavoriteExistsRequest existsRequest) {
        return ResultUtils.success(favoriteService.listExistingKeys(existsRequest.getItems()));
    }
}
