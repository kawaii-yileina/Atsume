package com.elaina.search.service.impl.script;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.script.ScriptDevTaskMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.service.script.ScriptDevTaskService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 脚本开发任务实现（A4.1）
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptDevTaskServiceImpl implements ScriptDevTaskService {

    private static final DateTimeFormatter TASK_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private static final int ERROR_MESSAGE_MAX = 1000;

    private final ScriptDevTaskMapper scriptDevTaskMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptDevTask createTask(ScriptDevKindEnum kind, String targetUrl,
                                    String requirement, String sourceScriptName) {
        ThrowUtils.throwIf(kind == null, ErrorCode.PARAMS_ERROR, "任务类型不合法");
        // 新建源必须给站点地址；修复源可以只给脚本名，地址由已生效的源补全。
        boolean fix = kind == ScriptDevKindEnum.FIX;
        ThrowUtils.throwIf(
                fix
                        ? StringUtils.isAllBlank(targetUrl, sourceScriptName)
                        : StringUtils.isBlank(targetUrl),
                ErrorCode.PARAMS_ERROR,
                fix ? "请选择要修复的脚本" : "目标站点地址不能为空");
        // 并发：同一时间仅允许一个进行中任务
        ThrowUtils.throwIf(countActive() > 0,
                ErrorCode.TOO_MANY_REQUEST_ERROR, "你有正在进行的开发任务，请稍后再试");
        ScriptDevTask task = new ScriptDevTask();
        task.setTaskNo(generateUniqueTaskNo());
        task.setKind(kind.getValue());
        task.setTargetUrl(StringUtils.trimToEmpty(targetUrl));
        task.setSourceScriptName(StringUtils.trimToNull(sourceScriptName));
        task.setRequirement(StringUtils.trimToEmpty(requirement));
        task.setStatus(ScriptDevTaskStatusEnum.QUEUED.getValue());
        task.setStage(ScriptDevTaskStatusEnum.QUEUED.getValue());
        task.setRoundNo(0);
        scriptDevTaskMapper.insert(task);
        log.info("script dev task created, taskNo={}, kind={}", task.getTaskNo(), kind.getValue());
        return task;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptDevTask getByTaskNo(String taskNo) {
        if (StringUtils.isBlank(taskNo)) {
            return null;
        }
        return scriptDevTaskMapper.selectOne(new LambdaQueryWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getTaskNo, taskNo));
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptDevTask getById(long id) {
        return scriptDevTaskMapper.selectById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptDevTask> page(long current, long pageSize) {
        return scriptDevTaskMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)),
                new LambdaQueryWrapper<ScriptDevTask>()
                        .orderByDesc(ScriptDevTask::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markRunning(long id, String stage, int roundNo) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStatus(ScriptDevTaskStatusEnum.RUNNING.getValue());
        update.setStage(stage);
        update.setRoundNo(roundNo);
        update.setErrorMessage("");
        updateUnlessCanceled(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStage(long id, String stage, int roundNo) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStage(stage);
        update.setRoundNo(roundNo);
        // 与 markRunning 一致：取消是终态，不允许后续阶段推进覆盖 stage
        updateUnlessCanceled(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markSucceeded(long id) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStatus(ScriptDevTaskStatusEnum.SUCCEEDED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.SUCCEEDED.getValue());
        updateUnlessCanceled(update);
        clearResumePoint(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markSucceededWithWarning(long id, String warningMessage) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStatus(ScriptDevTaskStatusEnum.SUCCEEDED_WITH_WARNING.getValue());
        update.setStage(ScriptDevTaskStatusEnum.SUCCEEDED_WITH_WARNING.getValue());
        update.setErrorMessage(StringUtils.abbreviate(StringUtils.trimToEmpty(warningMessage), ERROR_MESSAGE_MAX));
        updateUnlessCanceled(update);
        clearResumePoint(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markFailed(long id, String errorMessage) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStatus(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setErrorMessage(StringUtils.abbreviate(StringUtils.trimToEmpty(errorMessage), ERROR_MESSAGE_MAX));
        updateUnlessCanceled(update);
        clearResumePoint(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markFailedWithResume(long id, String errorMessage, String resumeNode,
                                     Long resumeRevisionId) {
        scriptDevTaskMapper.update(null, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, id)
                .ne(ScriptDevTask::getStatus, ScriptDevTaskStatusEnum.CANCELED.getValue())
                .set(ScriptDevTask::getStatus, ScriptDevTaskStatusEnum.FAILED.getValue())
                .set(ScriptDevTask::getStage, ScriptDevTaskStatusEnum.FAILED.getValue())
                .set(ScriptDevTask::getErrorMessage,
                        StringUtils.abbreviate(StringUtils.trimToEmpty(errorMessage), ERROR_MESSAGE_MAX))
                .set(ScriptDevTask::getResumeNode, resumeNode)
                .set(ScriptDevTask::getResumeRevisionId, resumeRevisionId)
                // 条件更新不会触发实体自动填充，这里显式刷新，列表才能显示最近一次失败时间
                .set(ScriptDevTask::getUpdateTime, LocalDateTime.now()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void clearResumePoint(long id) {
        scriptDevTaskMapper.update(null, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, id)
                .set(ScriptDevTask::getResumeNode, null)
                .set(ScriptDevTask::getResumeRevisionId, null));
    }

    /**
     * 状态推进时排除已取消任务：取消是终态，不允许后续 markRunning/Succeeded/Failed 覆盖。
     *
     * 条件更新不会触发实体自动填充，这里显式刷新更新时间，否则重试任务的列表时间仍停在创建时。
     */
    private void updateUnlessCanceled(ScriptDevTask update) {
        update.setUpdateTime(LocalDateTime.now());
        scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, update.getId())
                .ne(ScriptDevTask::getStatus, ScriptDevTaskStatusEnum.CANCELED.getValue()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int failActiveTasks(String reason) {
        ScriptDevTask update = new ScriptDevTask();
        update.setStatus(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setErrorMessage(StringUtils.abbreviate(StringUtils.trimToEmpty(reason), ERROR_MESSAGE_MAX));
        return scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue()));
    }

    @Override
    @Transactional(readOnly = true)
    public int countActive() {
        return Math.toIntExact(scriptDevTaskMapper.selectCount(new LambdaQueryWrapper<ScriptDevTask>()
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue())));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(long taskId) {
        ScriptDevTask task = scriptDevTaskMapper.selectById(taskId);
        if (task == null) {
            return false;
        }
        ScriptDevTask update = new ScriptDevTask();
        update.setId(taskId);
        update.setStatus(ScriptDevTaskStatusEnum.CANCELED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.CANCELED.getValue());
        // 条件更新不会触发实体自动填充，显式刷新，列表时间才会显示取消时间
        update.setUpdateTime(LocalDateTime.now());
        // CAS：仅 QUEUED/RUNNING 可取消，避免并发下把已成功/已失败的任务覆盖为取消
        return scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, taskId)
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue())
                .set(ScriptDevTask::getResumeNode, null)
                .set(ScriptDevTask::getResumeRevisionId, null)) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean retry(long taskId) {
        ScriptDevTask task = scriptDevTaskMapper.selectById(taskId);
        if (task == null) {
            return false;
        }
        ScriptDevTask update = new ScriptDevTask();
        update.setId(taskId);
        update.setStatus(ScriptDevTaskStatusEnum.QUEUED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.QUEUED.getValue());
        // 条件更新不会触发实体自动填充，显式刷新，列表时间才会显示重新排队时间
        update.setUpdateTime(LocalDateTime.now());
        // 有续跑点时保留当前轮次，时间线能看出这是同一次修订的再次尝试
        if (StringUtils.isBlank(task.getResumeNode())) {
            update.setRoundNo(0);
        }
        update.setErrorMessage("");
        // CAS：仅 FAILED/CANCELED 终态可重跑，双击/并发重试只会成功一次
        return scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, taskId)
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.FAILED.getValue(),
                        ScriptDevTaskStatusEnum.CANCELED.getValue())) > 0;
    }

    @Override
    public ScriptDevTaskVO toVo(ScriptDevTask task) {
        if (task == null) {
            return null;
        }
        ScriptPipelineNodeId resumeNode = ScriptPipelineNodeId.fromName(task.getResumeNode());
        return ScriptDevTaskVO.builder()
                .id(task.getId())
                .taskNo(task.getTaskNo())
                .kind(task.getKind())
                .targetUrl(task.getTargetUrl())
                .sourceScriptName(task.getSourceScriptName())
                .status(task.getStatus())
                .stage(task.getStage())
                .roundNo(task.getRoundNo())
                .errorMessage(task.getErrorMessage())
                .resumeNode(task.getResumeNode())
                .resumeNodeText(resumeNode == null ? "" : resumeNode.getDisplayName())
                .resumeRevisionId(task.getResumeRevisionId())
                .createTime(task.getCreateTime())
                .updateTime(task.getUpdateTime())
                .build();
    }

    /**
     * 生成唯一任务号：SD + 时间戳 + 随机十六进制，冲突时重试
     */
    private String generateUniqueTaskNo() {
        for (int i = 0; i < 5; i++) {
            String candidate = "SD" + TASK_NO_FORMAT.format(LocalDateTime.now())
                    + Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000000)).toUpperCase();
            Long count = scriptDevTaskMapper.selectCount(new LambdaQueryWrapper<ScriptDevTask>()
                    .eq(ScriptDevTask::getTaskNo, candidate));
            if (count == null || count == 0) {
                return candidate;
            }
        }
        // 极端情况下兜底：时间戳 + 纳秒
        return "SD" + TASK_NO_FORMAT.format(LocalDateTime.now()) + System.nanoTime();
    }
}
