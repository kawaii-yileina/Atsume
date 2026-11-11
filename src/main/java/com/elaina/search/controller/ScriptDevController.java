package com.elaina.search.controller;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.ScriptDevTaskVO;
import com.elaina.search.model.vo.ScriptRevisionVO;
import com.elaina.search.model.vo.ScriptSourceVO;
import com.elaina.search.service.ScriptDevAppService;
import com.elaina.search.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本工坊用户接口（A4.1 P4）：开发任务、修订、私有源启用（需登录）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script")
@RequiredArgsConstructor
public class ScriptDevController {

    private final ScriptDevAppService scriptDevAppService;

    private final UserService userService;

    /**
     * 发起开发任务（异步执行，返回任务号供轮询）
     */
    @PostMapping("/dev/tasks")
    public BaseResponse<ScriptDevTaskVO> createTask(@RequestBody @Valid ScriptDevTaskCreateRequest request,
                                                    HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.createTask(currentUserId(httpRequest), request));
    }

    /**
     * 查询任务状态（按任务号）
     */
    @GetMapping("/dev/tasks/{taskNo}")
    public BaseResponse<ScriptDevTaskVO> getTask(@PathVariable String taskNo,
                                                 HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.getTask(currentUserId(httpRequest), taskNo));
    }

    /**
     * 我的开发任务分页
     */
    @GetMapping("/dev/tasks")
    public BaseResponse<IPage<ScriptDevTaskVO>> listTasks(@RequestParam(defaultValue = "1") long current,
                                                          @RequestParam(defaultValue = "10") long pageSize,
                                                          HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.listTasks(currentUserId(httpRequest), current, pageSize));
    }

    /**
     * 取消排队中/执行中的开发任务（仅本人）
     */
    @PostMapping("/dev/tasks/{id}/cancel")
    public BaseResponse<Boolean> cancelTask(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.cancel(currentUserId(httpRequest), id));
    }

    /**
     * 重新开始失败/已取消的开发任务（仅本人）
     */
    @PostMapping("/dev/tasks/{id}/retry")
    public BaseResponse<Boolean> retryTask(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.retry(currentUserId(httpRequest), id));
    }

    /**
     * 我的修订分页
     */
    @GetMapping("/revisions")
    public BaseResponse<IPage<ScriptRevisionVO>> listRevisions(@RequestParam(defaultValue = "1") long current,
                                                               @RequestParam(defaultValue = "10") long pageSize,
                                                               HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.listRevisions(currentUserId(httpRequest), current, pageSize));
    }

    /**
     * 修订详情
     */
    @GetMapping("/revisions/{id}")
    public BaseResponse<ScriptRevisionVO> getRevision(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.getRevision(currentUserId(httpRequest), id));
    }

    /**
     * 启用私有源（owner 自助）
     */
    @PostMapping("/revisions/{id}/apply")
    public BaseResponse<Boolean> apply(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.apply(currentUserId(httpRequest), id));
    }

    /**
     * 申请公开（转管理员审核）
     */
    @PostMapping("/revisions/{id}/request-public")
    public BaseResponse<Boolean> requestPublic(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.requestPublic(currentUserId(httpRequest), id));
    }

    /**
     * 删除自己的修订（已生效不可删）
     */
    @DeleteMapping("/revisions/{id}")
    public BaseResponse<Boolean> deleteRevision(@PathVariable long id, HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.deleteRevision(currentUserId(httpRequest), id));
    }

    /**
     * 对当前用户可见的生效脚本源（含私有）
     */
    @GetMapping("/sources")
    public BaseResponse<List<ScriptSourceVO>> listSources(HttpServletRequest httpRequest) {
        return ResultUtils.success(scriptDevAppService.listSources(currentUserIdOrNull(httpRequest)));
    }

    private long currentUserId(HttpServletRequest request) {
        return userService.getLoginUserMustLogin(request).getId();
    }

    private Long currentUserIdOrNull(HttpServletRequest request) {
        com.elaina.search.model.vo.LoginUserVO loginUser = userService.getLoginUser(request);
        return loginUser == null ? null : loginUser.getId();
    }
}
