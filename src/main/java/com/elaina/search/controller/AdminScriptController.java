package com.elaina.search.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.entity.ScriptSource;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.ScriptRevisionDetailVO;
import com.elaina.search.model.vo.ScriptRevisionVO;
import com.elaina.search.script.doctor.ReviewVerdict;
import com.elaina.search.service.ScriptAdminService;
import com.elaina.search.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本工坊管理接口（A4.1 P5，admin）：公开审核、AI 预审、源禁用/启用
 *
 * @author elaina
 */
@RestController
@RequestMapping("/admin/script")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class AdminScriptController {

    private final ScriptAdminService scriptAdminService;

    private final UserService userService;

    /**
     * 修订列表（可按状态过滤）
     */
    @GetMapping("/revisions")
    public BaseResponse<IPage<ScriptRevisionVO>> pageRevisions(@RequestParam(defaultValue = "1") long current,
                                                               @RequestParam(defaultValue = "10") long pageSize,
                                                               @RequestParam(required = false) String status) {
        return ResultUtils.success(scriptAdminService.pageRevisions(current, pageSize, status));
    }

    /**
     * 修订详情（含审计事件）
     */
    @GetMapping("/revisions/{id}")
    public BaseResponse<ScriptRevisionDetailVO> revisionDetail(@PathVariable long id) {
        return ResultUtils.success(scriptAdminService.getRevisionDetail(id));
    }

    /**
     * 管理员触发独立 AI 复审（仅参考）
     */
    @PostMapping("/revisions/{id}/ai-review")
    public BaseResponse<ReviewVerdict> aiReview(@PathVariable long id, HttpServletRequest request) {
        return ResultUtils.success(scriptAdminService.aiReview(id, adminId(request)));
    }

    /**
     * 放行公开申请
     */
    @PostMapping("/revisions/{id}/approve")
    public BaseResponse<Boolean> approve(@PathVariable long id, HttpServletRequest request) {
        return ResultUtils.success(scriptAdminService.approve(id, adminId(request)));
    }

    /**
     * 驳回公开申请
     */
    @PostMapping("/revisions/{id}/reject")
    public BaseResponse<Boolean> reject(@PathVariable long id,
                                        @RequestParam(required = false) String reason,
                                        HttpServletRequest request) {
        return ResultUtils.success(scriptAdminService.reject(id, adminId(request), reason));
    }

    /**
     * 生效源列表
     */
    @GetMapping("/sources")
    public BaseResponse<IPage<ScriptSource>> pageSources(@RequestParam(defaultValue = "1") long current,
                                                         @RequestParam(defaultValue = "10") long pageSize,
                                                         @RequestParam(required = false) String visibility,
                                                         @RequestParam(required = false) String status) {
        return ResultUtils.success(scriptAdminService.pageSources(current, pageSize, visibility, status));
    }

    /**
     * 禁用脚本源（立即从注册表剔除）
     */
    @PostMapping("/sources/{id}/disable")
    public BaseResponse<Boolean> disableSource(@PathVariable long id, HttpServletRequest request) {
        return ResultUtils.success(scriptAdminService.disableSource(id, adminId(request)));
    }

    /**
     * 启用脚本源
     */
    @PostMapping("/sources/{id}/enable")
    public BaseResponse<Boolean> enableSource(@PathVariable long id, HttpServletRequest request) {
        return ResultUtils.success(scriptAdminService.enableSource(id, adminId(request)));
    }

    private long adminId(HttpServletRequest request) {
        return userService.getLoginUserMustLogin(request).getId();
    }
}
