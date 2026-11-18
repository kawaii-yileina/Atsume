package com.elaina.search.service.user;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.elaina.search.model.dto.user.EmailCodeRequest;
import com.elaina.search.model.dto.user.EmailLoginRequest;
import com.elaina.search.model.dto.user.ResetPasswordRequest;
import com.elaina.search.model.dto.user.UserAddRequest;
import com.elaina.search.model.dto.user.UserLoginRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.dto.user.UserRegisterRequest;
import com.elaina.search.model.dto.user.UserUpdateRequest;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.vo.user.GitHubUserInfo;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.user.UserVO;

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
     * 发送邮箱验证码。
     */
    void sendEmailCode(EmailCodeRequest request);

    /**
     * 邮箱验证码登录。
     */
    LoginUserVO emailLogin(EmailLoginRequest request, HttpServletRequest httpRequest);

    /**
     * 邮箱验证码重置密码。
     */
    boolean resetPassword(ResetPasswordRequest request);

    /**
     * GitHub OAuth 登录：按 openid 查找/创建并写入会话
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
     * 资料修改后刷新 Session 中的登录用户快照。
     */
    void refreshLoginUser(HttpServletRequest request);

    /**
     * 实体转展示 VO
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
