package com.elaina.search.controller.content;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.PageRequest;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.post.PostOperateRequest;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.service.content.PostFavourService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子收藏接口
 *
 * @author elaina
 */
@RestController
@RequestMapping("/post/favour")
@RequiredArgsConstructor
public class PostFavourController {

    private final PostFavourService postFavourService;

    private final UserService userService;

    @PostMapping("/do")
    public BaseResponse<Boolean> doFavour(@RequestBody @Valid PostOperateRequest operateRequest,
                                          HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        boolean result = postFavourService.doFavour(operateRequest.getPostId(), loginUser.getId());
        return ResultUtils.success(result);
    }

    @GetMapping("/my/list")
    public BaseResponse<IPage<PostVO>> listMyFavour(@RequestParam(defaultValue = "1") long current,
                                                    @RequestParam(defaultValue = "10") long pageSize,
                                                    HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        ThrowUtils.throwIf(pageSize > PageRequest.MAX_PAGE_SIZE, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(postFavourService.listMyFavourPostByPage(
                loginUser.getId(), Math.max(current, 1), Math.min(pageSize, PageRequest.MAX_PAGE_SIZE)));
    }
}
