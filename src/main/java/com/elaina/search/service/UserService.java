package com.elaina.search.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.user.UserAddRequest;
import com.elaina.search.model.dto.user.UserLoginRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.dto.user.UserRegisterRequest;
import com.elaina.search.model.dto.user.UserUpdateRequest;
import com.elaina.search.model.entity.User;
import com.elaina.search.model.vo.GitHubUserInfo;
import com.elaina.search.model.vo.LoginUserVO;
import com.elaina.search.model.vo.UserVO;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 用户服务
 *
 * @author elaina
 */
public interface UserService extends IService<User> {

    /**
     * 账号密码注册
     */
    long userRegister(UserRegisterRequest registerRequest);

    /**
     * 账号密码登录（成功后写入会话）
     */
    LoginUserVO userLogin(UserLoginRequest loginRequest, HttpServletRequest request);

    /**
     * GitHub OAuth 登录：按 openid 查号/建号并写入会话
     */
    LoginUserVO githubLogin(GitHubUserInfo githubUserInfo, HttpServletRequest request);

    /**
     * 退出登录（销毁会话）
     */
    boolean userLogout(HttpServletRequest request);

    /**
     * 获取当前登录用户，未登录返回 null
     */
    LoginUserVO getLoginUser(HttpServletRequest request);

    /**
     * 获取当前登录用户，未登录直接抛 40100
     */
    LoginUserVO getLoginUserMustLogin(HttpServletRequest request);

    /**
     * 实体转脱敏 VO
     */
    UserVO getUserVO(User user);

    /**
     * 分页实体转脱敏 VO
     */
    IPage<UserVO> getUserVOPage(IPage<User> userPage);

    /**
     * 条件分页查询用户（管理员全量条件 / 普通用户受 my 参数约束）
     */
    IPage<User> pageUsers(UserQueryRequest queryRequest, LoginUserVO loginUser);

    /**
     * 管理员新增用户
     */
    long addUser(UserAddRequest addRequest);

    /**
     * 更新用户信息（水平越权防护：普通用户仅可改本人）
     */
    boolean updateUser(UserUpdateRequest updateRequest, LoginUserVO loginUser);

    /**
     * 管理员删除用户
     */
    boolean deleteUser(long id, LoginUserVO loginUser);
}
