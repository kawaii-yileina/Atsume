package com.elaina.search.controller.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.model.vo.script.timeline.ScriptTaskTimelineVO;
import com.elaina.search.service.script.ScriptDevAppService;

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
 * 脚本工坊接口：提交生成任务、查看修订、应用脚本源。
 *
 * 本地单用户场景下不区分公开/私有，任何通过校验的修订都直接应用到本机。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script")
@RequiredArgsConstructor
public class ScriptDevController {

    private final ScriptDevAppService scriptDevAppService;

    @PostMapping("/dev/tasks")
    public BaseResponse<ScriptDevTaskVO> createTask(@RequestBody @Valid ScriptDevTaskCreateRequest body) {
        return ResultUtils.success(scriptDevAppService.createTask(body));
    }

    @GetMapping("/dev/tasks/{taskNo}")
    public BaseResponse<ScriptDevTaskVO> getTask(@PathVariable String taskNo) {
        return ResultUtils.success(scriptDevAppService.getTask(taskNo));
    }

    @GetMapping("/dev/tasks")
    public BaseResponse<IPage<ScriptDevTaskVO>> listTasks(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize) {
        return ResultUtils.success(scriptDevAppService.listTasks(
                Math.max(current, 1), Math.max(pageSize, 1)));
    }

    @PostMapping("/dev/tasks/{id}/cancel")
    public BaseResponse<Boolean> cancelTask(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.cancel(id));
    }

    @PostMapping("/dev/tasks/{id}/retry")
    public BaseResponse<Boolean> retryTask(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.retry(id));
    }

    /**
     * 任务时间线：按轮分组的事件 + 当前动作 + 结论/下一步。
     */
    @GetMapping("/dev/tasks/{id}/timeline")
    public BaseResponse<ScriptTaskTimelineVO> getTaskTimeline(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.getTaskTimeline(id));
    }

    @GetMapping("/revisions")
    public BaseResponse<IPage<ScriptRevisionVO>> listRevisions(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize) {
        return ResultUtils.success(scriptDevAppService.listRevisions(
                Math.max(current, 1), Math.max(pageSize, 1)));
    }

    @GetMapping("/revisions/{id}")
    public BaseResponse<ScriptRevisionVO> getRevision(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.getRevision(id));
    }

    @PostMapping("/revisions/{id}/apply")
    public BaseResponse<Boolean> applyRevision(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.apply(id));
    }

    @DeleteMapping("/revisions/{id}")
    public BaseResponse<Boolean> deleteRevision(@PathVariable long id) {
        return ResultUtils.success(scriptDevAppService.deleteRevision(id));
    }

    @GetMapping("/sources")
    public BaseResponse<List<ScriptSourceVO>> mySources() {
        return ResultUtils.success(scriptDevAppService.listSources());
    }
}
