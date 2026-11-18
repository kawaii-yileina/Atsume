package com.elaina.search.controller.content;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.post.PostOperateRequest;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.content.PostThumbService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子点赞接口
 *
 * @author elaina
 */
@RestController
@RequestMapping("/post/thumb")
@RequiredArgsConstructor
public class PostThumbController {

    private final PostThumbService postThumbService;

    private final UserService userService;

    @PostMapping("/do")
    public BaseResponse<Boolean> doThumb(@RequestBody @Valid PostOperateRequest operateRequest,
                                         HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        boolean result = postThumbService.doThumb(operateRequest.getPostId(), loginUser.getId());
        return ResultUtils.success(result);
    }
}
