package com.elaina.search.controller.personal;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.PageRequest;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.favorite.FavoriteAddRequest;
import com.elaina.search.model.dto.favorite.FavoriteExistsRequest;
import com.elaina.search.model.entity.personal.FavoriteItem;
import com.elaina.search.model.vo.personal.FavoriteItemVO;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.personal.FavoriteService;
import com.elaina.search.service.user.UserService;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 跨源收藏接口（创新特性①）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/favorite")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    private final UserService userService;

    /**
     * 收藏（跨源统一模型，幂等）
     */
    @PostMapping("/add")
    public BaseResponse<Long> addFavorite(@RequestBody @Valid FavoriteAddRequest addRequest,
                                          HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(favoriteService.addFavorite(addRequest, loginUser.getId()));
    }

    /**
     * 取消收藏
     */
    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> removeFavorite(@PathVariable long id, HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(favoriteService.removeFavorite(id, loginUser.getId()));
    }

    /**
     * 我的收藏分页（可按内容类型过滤）
     */
    @GetMapping("/my/list")
    public BaseResponse<IPage<FavoriteItemVO>> listMyFavorites(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String contentType,
            HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        ThrowUtils.throwIf(pageSize > PageRequest.MAX_PAGE_SIZE, ErrorCode.PARAMS_ERROR);
        IPage<FavoriteItem> page = favoriteService.listMyFavorites(
                loginUser.getId(), contentType, Math.max(current, 1), Math.min(pageSize, PageRequest.MAX_PAGE_SIZE));
        return ResultUtils.success(page.convert(favoriteService::toVo));
    }

    /**
     * 是否已收藏（卡片回显状态；未登录一律 false，前端不弹登录引导）
     */
    @GetMapping("/exists")
    public BaseResponse<Boolean> isFavorited(@RequestParam String contentType,
                                             @RequestParam String contentKey,
                                             HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        if (loginUser == null) {
            return ResultUtils.success(false);
        }
        return ResultUtils.success(favoriteService.isFavorited(
                loginUser.getId(), contentType, contentKey));
    }

    /**
     * 收藏开关：未收藏则收藏（true），已收藏则取消（false）
     */
    @PostMapping("/toggle")
    public BaseResponse<Boolean> toggleFavorite(@RequestBody @Valid FavoriteAddRequest addRequest,
                                                HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(favoriteService.toggleFavorite(addRequest, loginUser.getId()));
    }

    /**
     * 批量查询收藏状态：一次 IO 回显整页卡片（替代逐卡片 N+1 请求）
     */
    @PostMapping("/exists/batch")
    public BaseResponse<List<String>> existsBatch(@RequestBody @Valid FavoriteExistsRequest existsRequest,
                                                  HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        if (loginUser == null) {
            return ResultUtils.success(List.of());
        }
        return ResultUtils.success(favoriteService.listExistingKeys(loginUser.getId(), existsRequest.getItems()));
    }
}
