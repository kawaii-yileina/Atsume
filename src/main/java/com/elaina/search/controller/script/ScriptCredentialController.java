package com.elaina.search.controller.script;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.script.ScriptCredentialSaveRequest;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户数据源凭据接口（A4.1 §9.8）：连接需登录的源（如 pixiv）
 * 凭据加密存储、永不回传明文；仅返回已配置的 host 清单。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script/credentials")
@RequiredArgsConstructor
public class ScriptCredentialController {

    private final ScriptCredentialService credentialService;

    private final UserService userService;

    /**
     * 已配置凭据的 host 清单（不含凭据内容）
     */
    @GetMapping
    public BaseResponse<List<String>> list(HttpServletRequest request) {
        return ResultUtils.success(credentialService.listHosts(currentUserId(request)));
    }

    /**
     * 保存/覆盖某 host 的凭据（明文入参，加密落库）
     */
    @PutMapping
    public BaseResponse<Boolean> save(@RequestBody @Valid ScriptCredentialSaveRequest saveRequest,
                                      HttpServletRequest request) {
        credentialService.saveCredential(currentUserId(request), saveRequest.getHost(),
                saveRequest.getScriptName(), saveRequest.getCredential());
        return ResultUtils.success(true);
    }

    /**
     * 删除某 host 的凭据
     */
    @DeleteMapping
    public BaseResponse<Boolean> delete(@RequestParam String host, HttpServletRequest request) {
        return ResultUtils.success(credentialService.deleteCredential(currentUserId(request), host));
    }

    private long currentUserId(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return loginUser.getId();
    }
}
