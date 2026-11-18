package com.elaina.search.controller.content;
import com.elaina.search.common.DeleteRequest;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.post.PostQueryRequest;
import com.elaina.search.model.dto.post.PostUpdateRequest;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.content.PostVO;
import com.elaina.search.service.content.PostService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 帖子接口
 *
 * @author elaina
 */
@RestController
@RequestMapping("/post")
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;

    private final UserService userService;

    /**
     * 新增帖子
     */
    @PostMapping("/add")
    public BaseResponse<Long> addPost(@RequestBody @Valid PostUpdateRequest updateRequest,
                                      HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        ThrowUtils.throwIf(updateRequest.getId() != null, ErrorCode.PARAMS_ERROR, "新增时不能携带 id");
        return ResultUtils.success(postService.doPostUpdate(updateRequest, loginUser));
    }

    /**
     * 更新帖子
     */
    @PostMapping("/update")
    public BaseResponse<Boolean> updatePost(@RequestBody @Valid PostUpdateRequest updateRequest,
                                            HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        ThrowUtils.throwIf(updateRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        postService.doPostUpdate(updateRequest, loginUser);
        return ResultUtils.success(true);
    }

    /**
     * 删除帖子
     */
    @PostMapping("/delete")
    public BaseResponse<Boolean> deletePost(@RequestBody com.elaina.search.common.DeleteRequest deleteRequest,
                                            HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        ThrowUtils.throwIf(deleteRequest == null || deleteRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        return ResultUtils.success(postService.deletePost(deleteRequest.getId(), loginUser));
    }

    /**
     * 帖子详情
     */
    @GetMapping("/get/vo")
    public BaseResponse<PostVO> getPostVOById(@RequestParam("postId") long postId) {
        ThrowUtils.throwIf(postId <= 0, ErrorCode.PARAMS_ERROR);
        PostVO postVO = postService.getPostVO(postService.getById(postId));
        ThrowUtils.throwIf(postVO == null, ErrorCode.NOT_FOUND_ERROR);
        return ResultUtils.success(postVO);
    }

    /**
     * 帖子分页列表（MySQL，按条件过滤；公开接口仅返回公开内容）
     */
    @PostMapping("/list/page/vo")
    public BaseResponse<IPage<PostVO>> listPostVOByPage(@RequestBody PostQueryRequest queryRequest,
                                                        HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        if (Boolean.TRUE.equals(queryRequest.getMy())) {
            ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR);
        }
        IPage<PostVO> voPage = postService.getPostVOPage(postService.pagePosts(queryRequest, loginUser));
        return ResultUtils.success(voPage);
    }

    /**
     * 我的帖子分页
     */
    @GetMapping("/my/list/page/vo")
    public BaseResponse<IPage<PostVO>> listMyPostVOByPage(@RequestParam(defaultValue = "1") long current,
                                                          @RequestParam(defaultValue = "10") long pageSize,
                                                          HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        PostQueryRequest queryRequest = new PostQueryRequest();
        queryRequest.setCurrent(current);
        queryRequest.setPageSize(pageSize);
        queryRequest.setMy(true);
        return ResultUtils.success(postService.getPostVOPage(postService.pagePosts(queryRequest, loginUser)));
    }

    /**
     * ES 全文检索帖子（聚合搜索与帖子 Tab 使用）
     */
    @PostMapping("/search/page/vo")
    public BaseResponse<IPage<PostVO>> searchPostVOByPage(@RequestBody PostQueryRequest queryRequest) {
        ThrowUtils.throwIf(StringUtils.isNotBlank(queryRequest.getSearchText())
                        && queryRequest.getSearchText().length() > 100,
                ErrorCode.PARAMS_ERROR, "搜索词过长");
        return ResultUtils.success(postService.getPostVOPage(postService.searchFromEs(queryRequest)));
    }

    /**
     * 管理端全量分页（无需登录态过滤）
     */
    @PostMapping("/list/page")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public BaseResponse<IPage<PostVO>> listPostByPage(@RequestBody PostQueryRequest queryRequest) {
        return ResultUtils.success(postService.getPostVOPage(postService.pagePosts(queryRequest, null)));
    }
}
