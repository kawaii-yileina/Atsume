package com.elaina.search.controller.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本源维护入口：脚本内容查看/编辑、可见性、图片代理。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script/sources")
@RequiredArgsConstructor
public class ScriptSourceController {

    private final ScriptSourceService scriptSourceService;

    private final ScriptRegistry scriptRegistry;

    private final UserService userService;

    @GetMapping("/{id}/content")
    public BaseResponse<Map<String, Object>> getContent(@PathVariable long id, HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        ScriptSource source = scriptSourceService.requireEditable(id, loginUser.getId(), admin);
        return ResultUtils.success(Map.<String, Object>of(
                "id", source.getId(),
                "scriptName", source.getScriptName(),
                "displayName", source.getDisplayName() == null ? "" : source.getDisplayName(),
                "content", source.getContent() == null ? "" : source.getContent()));
    }

    @PutMapping("/{id}/content")
    public BaseResponse<Boolean> updateContent(@PathVariable long id,
                                               @RequestBody Map<String, Object> body,
                                               HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        Object raw = body == null ? null : body.get("content");
        if (!(raw instanceof String content) || content.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "content 不能为空");
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        boolean updated = scriptSourceService.updateContent(id, loginUser.getId(), admin, content);
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }

    @PutMapping("/{id}/status")
    public BaseResponse<Boolean> updateStatus(@PathVariable long id,
                                              @RequestBody Map<String, Object> body,
                                              HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        Object raw = body == null ? null : body.get("status");
        ScriptSourceStatusEnum status = raw instanceof String text
                ? ScriptSourceStatusEnum.getEnumByValue(text) : null;
        if (status == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "status 只能为 ACTIVE 或 DISABLED");
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        boolean updated = scriptSourceService.updateStatus(id, loginUser.getId(), admin, status);
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }

    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> delete(@PathVariable long id, HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        boolean deleted = scriptSourceService.delete(id, loginUser.getId(), admin);
        if (deleted) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(deleted);
    }

    @PutMapping("/{id}/visibility")
    public BaseResponse<Boolean> updateVisibility(@PathVariable long id,
                                                  @RequestBody Map<String, Object> body,
                                                  HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        Object raw = body == null ? null : body.get("visibility");
        if (!(raw instanceof String visibility) || visibility.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "visibility 不能为空");
        }
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        boolean updated = scriptSourceService.updateVisibility(id, loginUser.getId(), admin, visibility);
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }

    @PutMapping("/{id}/image-proxy")
    public BaseResponse<Boolean> updateImageProxy(@PathVariable long id,
                                                  @RequestBody Map<String, Object> body,
                                                  HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        boolean admin = UserRoleEnum.ADMIN.getValue().equals(loginUser.getUserRole());
        boolean updated;
        Object flag = body == null ? null : body.get("imageProxy");
        if (flag instanceof Boolean imageProxy) {
            // 脚本级开关：代理该脚本返回的全部图片
            updated = scriptSourceService.updateImageProxyFlag(id, loginUser.getId(), admin, imageProxy);
        } else {
            Object raw = body == null ? null : body.get("imageProxyHosts");
            if (raw != null && !(raw instanceof List<?>)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "imageProxyHosts 必须是数组");
            }
            List<String> hosts = new ArrayList<>();
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null) {
                        hosts.add(String.valueOf(item));
                    }
                }
            }
            updated = scriptSourceService.updateImageProxyHosts(id, loginUser.getId(), admin, hosts);
        }
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }
}
