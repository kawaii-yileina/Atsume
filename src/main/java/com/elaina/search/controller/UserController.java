package com.elaina.search.controller;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.constant.UserConstant;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.github.GitHubApiClient;
import com.elaina.search.model.dto.user.UserAddRequest;
import com.elaina.search.model.dto.user.UserLoginRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.dto.user.UserRegisterRequest;
import com.elaina.search.model.dto.user.UserUpdateRequest;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.model.vo.UserVO;
import com.elaina.search.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.elaina.search.model.entity.User;

/**
 * 用户接口
 *
 * @author elaina
 */
@RestController
@RequestMapping("/user")
@Slf4j
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    private final GitHubApiClient gitHubApiClient;

    // ==================== 账号体系 ====================

    @PostMapping("/register")
    public BaseResponse<Long> userRegister(@RequestBody @Valid UserRegisterRequest registerRequest) {
        return ResultUtils.success(userService.userRegister(registerRequest));
    }

    @PostMapping("/login")
    public BaseResponse<LoginUserVO> userLogin(@RequestBody @Valid UserLoginRequest loginRequest,
                                               HttpServletRequest request) {
        return ResultUtils.success(userService.userLogin(loginRequest, request));
    }

    /**
     * GitHub OAuth 回调：前端拿到 code 后调用本接口完成登录
     */
    @GetMapping("/github/login/callback")
    public BaseResponse<LoginUserVO> githubLoginCallback(@RequestParam("code") String code,
                                                         HttpServletRequest request) {
        ThrowUtils.throwIf(code == null || code.isBlank(), ErrorCode.PARAMS_ERROR, "授权码为空");
        var githubUserInfo = gitHubApiClient.fetchUserInfo(code);
        return ResultUtils.success(userService.githubLogin(githubUserInfo, request));
    }

    @PostMapping("/logout")
    public BaseResponse<Boolean> userLogout(HttpServletRequest request) {
        ThrowUtils.throwIf(userService.getLoginUser(request) == null, ErrorCode.OPERATION_ERROR, "未登录");
        return ResultUtils.success(userService.userLogout(request));
    }

    @GetMapping("/current")
    public BaseResponse<LoginUserVO> getCurrentUser(HttpServletRequest request) {
        return ResultUtils.success(userService.getLoginUser(request));
    }

    // ==================== 查询 ====================

    /**
     * 用户公开主页信息（脱敏 VO）
     */
    @GetMapping("/get/vo")
    public BaseResponse<UserVO> getUserVOById(@RequestParam("userId") long userId) {
        ThrowUtils.throwIf(userId <= 0, ErrorCode.PARAMS_ERROR);
        User user = userService.getById(userId);
        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR);
        return ResultUtils.success(userService.getUserVO(user));
    }

    @PostMapping("/search")
    public BaseResponse<IPage<UserVO>> searchUsers(@RequestBody UserQueryRequest queryRequest,
                                                   HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUser(request);
        ThrowUtils.throwIf(loginUser == null && Boolean.TRUE.equals(queryRequest.getMy()),
                ErrorCode.NOT_LOGIN_ERROR);
        IPage<UserVO> voPage = userService.getUserVOPage(userService.pageUsers(queryRequest, loginUser));
        return ResultUtils.success(voPage);
    }

    // ==================== 个人信息维护 ====================

    @PostMapping("/update")
    public BaseResponse<Boolean> updateUser(@RequestBody @Valid UserUpdateRequest updateRequest,
                                            HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(userService.updateUser(updateRequest, loginUser));
    }

    // ==================== 管理端 ====================

    @PostMapping("/list/page")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public BaseResponse<IPage<UserVO>> listUsersByPage(@RequestBody UserQueryRequest queryRequest) {
        return ResultUtils.success(userService.getUserVOPage(userService.pageUsers(queryRequest, null)));
    }

    @PostMapping("/add")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public BaseResponse<Long> addUser(@RequestBody @Valid UserAddRequest addRequest) {
        return ResultUtils.success(userService.addUser(addRequest));
    }

    @PostMapping("/delete")
    @AuthCheck(mustRole = UserRoleEnum.ADMIN)
    public BaseResponse<Boolean> deleteUser(@RequestBody com.elaina.search.common.DeleteRequest deleteRequest,
                                            HttpServletRequest request) {
        ThrowUtils.throwIf(deleteRequest == null || deleteRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(userService.deleteUser(deleteRequest.getId(), loginUser));
    }
}
