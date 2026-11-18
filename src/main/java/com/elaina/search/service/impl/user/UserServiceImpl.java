package com.elaina.search.service.impl.user;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.constant.UserConstant;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.github.GitHubApiClient;
import com.elaina.search.manager.LoginAttemptLimiter;
import com.elaina.search.mapper.user.UserMapper;
import com.elaina.search.model.dto.user.EmailCodeRequest;
import com.elaina.search.model.dto.user.EmailLoginRequest;
import com.elaina.search.model.dto.user.ResetPasswordRequest;
import com.elaina.search.model.dto.user.UserAddRequest;
import com.elaina.search.model.dto.user.UserLoginRequest;
import com.elaina.search.model.dto.user.UserQueryRequest;
import com.elaina.search.model.dto.user.UserRegisterRequest;
import com.elaina.search.model.dto.user.UserUpdateRequest;
import com.elaina.search.model.entity.user.User;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.GitHubUserInfo;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.user.UserVO;
import com.elaina.search.service.user.EmailCodeService;
import com.elaina.search.service.user.UserService;
import com.elaina.search.utils.http.NetUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 用户服务实现
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private final LoginAttemptLimiter loginAttemptLimiter;

    private final GitHubApiClient gitHubApiClient;

    private final EmailCodeService emailCodeService;

    // ==================== 注册 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long userRegister(UserRegisterRequest registerRequest) {
        String userAccount = registerRequest.getUserAccount();
        String userPassword = registerRequest.getUserPassword();
        String checkPassword = registerRequest.getCheckPassword();
        String email = emailCodeService.normalizeEmail(registerRequest.getEmail());

        validatePasswordRule(userPassword);
        ThrowUtils.throwIf(!userPassword.equals(checkPassword),
                ErrorCode.PARAMS_ERROR, "两次输入的密码不一致");
        // 账号格式：字母开头，含字母数字下划线
        ThrowUtils.throwIf(!userAccount.matches("^[a-zA-Z][a-zA-Z0-9_]{3,31}$"),
                ErrorCode.PARAMS_ERROR, "账号须以字母开头，仅含字母数字下划线");

        emailCodeService.verify(email, registerRequest.getEmailCode(), "REGISTER");
        synchronized (this) {
            ThrowUtils.throwIf(accountExists(userAccount), ErrorCode.PARAMS_ERROR, "账号已被注册");
            ThrowUtils.throwIf(emailExists(email), ErrorCode.PARAMS_ERROR, "邮箱已被注册");
            User user = new User();
            user.setUserAccount(userAccount);
            user.setEmail(email);
            user.setUserPassword(BCrypt.hashpw(userPassword));
            user.setUserName("用户" + RandomUtil.randomNumbers(6));
            user.setUserRole(UserConstant.DEFAULT_ROLE);
            boolean saved = this.save(user);
            ThrowUtils.throwIf(!saved, ErrorCode.SYSTEM_ERROR, "注册失败，请稍后重试");
            log.info("user registered, id={}, account={}", user.getId(), maskAccount(userAccount));
            return user.getId();
        }
    }

    // ==================== 登录 ====================

    @Override
    public LoginUserVO userLogin(UserLoginRequest loginRequest, HttpServletRequest request) {
        String account = loginRequest.getUserAccount();
        String password = loginRequest.getUserPassword();
        String ip = NetUtils.getClientIp(request);

        ThrowUtils.throwIf(!loginAttemptLimiter.allow(ip, account),
                ErrorCode.TOO_MANY_REQUEST_ERROR, "尝试次数过多，请一分钟后再试");

        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getUserAccount, account));
        if (user == null || !BCrypt.checkpw(password, user.getUserPassword())) {
            loginAttemptLimiter.recordFailure(ip, account);
            // 错误提示模糊化，不暴露账号是否存在
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号或密码错误");
        }

        loginAttemptLimiter.clear(ip, account);
        LoginUserVO loginUserVO = toLoginUserVO(user);
        setUserLoginState(request, loginUserVO);
        log.info("user logged in, id={}", user.getId());
        return loginUserVO;
    }

    @Override
    public void sendEmailCode(EmailCodeRequest request) {
        String email = emailCodeService.normalizeEmail(request.getEmail());
        String purpose = request.getPurpose() == null ? "" : request.getPurpose().trim().toUpperCase();
        if ("REGISTER".equals(purpose)) {
            ThrowUtils.throwIf(emailExists(email), ErrorCode.PARAMS_ERROR, "邮箱已被注册");
        } else if ("LOGIN".equals(purpose)) {
            ThrowUtils.throwIf(!emailExists(email), ErrorCode.PARAMS_ERROR, "邮箱未注册");
        } else if ("RESET".equals(purpose)) {
            ThrowUtils.throwIf(!emailExists(email), ErrorCode.PARAMS_ERROR, "邮箱未注册");
        }
        emailCodeService.send(email, purpose);
    }

    @Override
    public LoginUserVO emailLogin(EmailLoginRequest loginRequest, HttpServletRequest request) {
        String email = emailCodeService.normalizeEmail(loginRequest.getEmail());
        emailCodeService.verify(email, loginRequest.getEmailCode(), "LOGIN");
        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        ThrowUtils.throwIf(user == null, ErrorCode.PARAMS_ERROR, "邮箱未注册");
        LoginUserVO loginUserVO = toLoginUserVO(user);
        setUserLoginState(request, loginUserVO);
        log.info("user logged in by email, id={}", user.getId());
        return loginUserVO;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean resetPassword(ResetPasswordRequest request) {
        String email = emailCodeService.normalizeEmail(request.getEmail());
        validatePasswordRule(request.getUserPassword());
        ThrowUtils.throwIf(!request.getUserPassword().equals(request.getCheckPassword()),
                ErrorCode.PARAMS_ERROR, "两次输入的密码不一致");
        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        ThrowUtils.throwIf(user == null, ErrorCode.PARAMS_ERROR, "邮箱未注册");
        emailCodeService.verify(email, request.getEmailCode(), "RESET");
        User update = new User();
        update.setId(user.getId());
        update.setUserPassword(BCrypt.hashpw(request.getUserPassword()));
        boolean saved = this.updateById(update);
        log.info("user password reset, id={}", user.getId());
        return saved;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginUserVO githubLogin(GitHubUserInfo githubUserInfo, HttpServletRequest request) {
        String openid = githubUserInfo.openid();
        User user = getOne(new LambdaQueryWrapper<User>().eq(User::getUnionid, openid));
        if (user == null) {
            user = createGitHubUser(githubUserInfo);
            log.info("github user created, id={}, openid={}", user.getId(), openid);
        }
        LoginUserVO loginUserVO = toLoginUserVO(user);
        setUserLoginState(request, loginUserVO);
        return loginUserVO;
    }

    private User createGitHubUser(GitHubUserInfo githubUserInfo) {
        User user = new User();
        user.setUserAccount("gh_" + githubUserInfo.openid());
        // GitHub 账号无本地密码，置为不可碰撞的随机串
        user.setUserPassword(BCrypt.hashpw(RandomUtil.randomString(32)));
        user.setUserName(StringUtils.defaultIfBlank(githubUserInfo.loginName(), "GitHub用户"));
        user.setUserAvatar(githubUserInfo.avatarUrl());
        user.setUserProfile(StringUtils.defaultString(githubUserInfo.bio()));
        user.setUserRole(UserConstant.DEFAULT_ROLE);
        user.setUnionid(githubUserInfo.openid());
        ThrowUtils.throwIf(!this.save(user), ErrorCode.SYSTEM_ERROR, "GitHub 登录失败");
        return user;
    }

    @Override
    public boolean userLogout(HttpServletRequest request) {
        if (request.getSession(false) != null) {
            request.getSession().invalidate();
        }
        return true;
    }

    // ==================== 会话 ====================

    @Override
    public LoginUserVO getLoginUser(HttpServletRequest request) {
        Object state = request.getSession().getAttribute(UserConstant.USER_LOGIN_STATE);
        if (state instanceof LoginUserVO loginUserVO) {
            return loginUserVO;
        }
        return null;
    }

    @Override
    public LoginUserVO getLoginUserMustLogin(HttpServletRequest request) {
        LoginUserVO loginUserVO = getLoginUser(request);
        ThrowUtils.throwIf(loginUserVO == null, ErrorCode.NOT_LOGIN_ERROR);
        return loginUserVO;
    }

    @Override
    public void refreshLoginUser(HttpServletRequest request) {
        LoginUserVO current = getLoginUser(request);
        if (current == null) {
            return;
        }
        User latest = this.getById(current.getId());
        if (latest != null) {
            setUserLoginState(request, toLoginUserVO(latest));
        }
    }

    private void setUserLoginState(HttpServletRequest request, LoginUserVO loginUserVO) {
        request.getSession().setAttribute(UserConstant.USER_LOGIN_STATE, loginUserVO);
    }

    // ==================== 查询与转换 ====================

    @Override
    public UserVO getUserVO(User user) {
        if (user == null) {
            return null;
        }
        return UserVO.builder()
                .id(user.getId())
                .userName(user.getUserName())
                .userAvatar(user.getUserAvatar())
                .userProfile(user.getUserProfile())
                .userRole(user.getUserRole())
                .createTime(user.getCreateTime())
                .build();
    }

    @Override
    public IPage<UserVO> getUserVOPage(IPage<User> userPage) {
        List<User> records = userPage.getRecords();
        IPage<UserVO> voPage = new Page<>(userPage.getCurrent(), userPage.getSize(), userPage.getTotal());
        if (CollectionUtils.isEmpty(records)) {
            return voPage;
        }
        voPage.setRecords(records.stream().map(this::getUserVO).collect(Collectors.toList()));
        return voPage;
    }

    @Override
    public IPage<User> pageUsers(UserQueryRequest queryRequest, LoginUserVO loginUser) {
        queryRequest.clamp();
        long current = queryRequest.getCurrent();
        long pageSize = queryRequest.getPageSize();

        // 普通用户仅允许按昵称模糊搜索；管理员放开全量条件
        boolean isAdmin = loginUser != null && UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        if (!isAdmin) {
            queryRequest.setUserAccount(null);
            queryRequest.setUserRole(null);
            queryRequest.setId(null);
            if (Boolean.TRUE.equals(queryRequest.getMy())) {
                ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR);
                queryRequest.setId(loginUser.getId());
            }
        }

        LambdaQueryWrapper<User> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(queryRequest.getId() != null, User::getId, queryRequest.getId());
        queryWrapper.like(StringUtils.isNotBlank(queryRequest.getUserName()), User::getUserName,
                queryRequest.getUserName());
        if (isAdmin) {
            queryWrapper.eq(StringUtils.isNotBlank(queryRequest.getUserAccount()), User::getUserAccount,
                    queryRequest.getUserAccount());
            queryWrapper.eq(StringUtils.isNotBlank(queryRequest.getUserRole()), User::getUserRole,
                    queryRequest.getUserRole());
        }
        return this.page(new Page<>(current, pageSize), queryWrapper);
    }

    // ==================== 管理端操作 ====================

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long addUser(UserAddRequest addRequest) {
        UserRoleEnum.validRole(addRequest.getUserRole());
        validatePasswordRule(addRequest.getUserPassword());
        synchronized (this) {
            ThrowUtils.throwIf(accountExists(addRequest.getUserAccount()), ErrorCode.PARAMS_ERROR, "账号已被注册");
            User user = new User();
            user.setUserAccount(addRequest.getUserAccount());
            user.setUserPassword(BCrypt.hashpw(addRequest.getUserPassword()));
            user.setUserName(addRequest.getUserName());
            user.setUserRole(addRequest.getUserRole());
            boolean saved = this.save(user);
            ThrowUtils.throwIf(!saved, ErrorCode.SYSTEM_ERROR, "创建用户失败");
            return user.getId();
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateUser(UserUpdateRequest updateRequest, LoginUserVO loginUser) {
        ThrowUtils.throwIf(updateRequest.getId() == null, ErrorCode.PARAMS_ERROR);
        boolean isAdmin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        // 水平越权防护：普通用户仅可修改本人信息
        ThrowUtils.throwIf(!isAdmin && !Objects.equals(updateRequest.getId(), loginUser.getId()),
                ErrorCode.NO_AUTH_ERROR);
        // 角色字段仅管理员可操作
        if (!isAdmin) {
            updateRequest.setUserRole(null);
        } else if (StringUtils.isNotBlank(updateRequest.getUserRole())) {
            UserRoleEnum.validRole(updateRequest.getUserRole());
        }
        if (updateRequest.getUserName() != null && StringUtils.isBlank(updateRequest.getUserName())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "昵称不能为空");
        }
        String avatar = updateRequest.getUserAvatar();
        if (StringUtils.isNotBlank(avatar)
                && !avatar.startsWith("http://")
                && !avatar.startsWith("https://")
                && !avatar.startsWith("/api/files/")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "头像地址不合法");
        }
        User user = new User();
        BeanUtil.copyProperties(updateRequest, user);
        return this.updateById(user);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteUser(long id, LoginUserVO loginUser) {
        ThrowUtils.throwIf(Objects.equals(id, loginUser.getId()),
                ErrorCode.PARAMS_ERROR, "不能删除当前登录账号");
        return this.removeById(id);
    }

    // ==================== 私有方法 ====================

    private boolean accountExists(String userAccount) {
        return this.count(new LambdaQueryWrapper<User>().eq(User::getUserAccount, userAccount)) > 0;
    }

    private boolean emailExists(String email) {
        return StringUtils.isNotBlank(email)
                && this.count(new LambdaQueryWrapper<User>().eq(User::getEmail, email)) > 0;
    }

    private void validatePasswordRule(String password) {
        ThrowUtils.throwIf(StringUtils.isBlank(password)
                        || password.length() < UserConstant.PASSWORD_MIN_LENGTH
                        || password.length() > UserConstant.PASSWORD_MAX_LENGTH,
                ErrorCode.PARAMS_ERROR, "密码长度须在 8~32 位之间");
        ThrowUtils.throwIf(!password.matches("^(?=.*[a-zA-Z])(?=.*\\d).+$"),
                ErrorCode.PARAMS_ERROR, "密码须同时包含字母和数字");
    }

    private LoginUserVO toLoginUserVO(User user) {
        return LoginUserVO.builder()
                .id(user.getId())
                .userAccount(user.getUserAccount())
                .email(user.getEmail())
                .userName(user.getUserName())
                .userAvatar(user.getUserAvatar())
                .userProfile(user.getUserProfile())
                .userRole(user.getUserRole())
                .createTime(user.getCreateTime())
                .build();
    }

    private String maskAccount(String account) {
        if (account.length() <= 2) {
            return "**";
        }
        return account.charAt(0) + "**" + account.charAt(account.length() - 1);
    }
}
