package com.elaina.search.service.impl.script;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.script.ScriptDevTaskMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.service.script.ScriptDevTaskService;

import cn.hutool.core.util.StrUtil;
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

    private final ScriptProperties scriptProperties;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptDevTask createTask(long userId, ScriptDevKindEnum kind, String targetUrl,
                                    String requirement, ScriptVisibilityEnum visibility) {
        ThrowUtils.throwIf(kind == null, ErrorCode.PARAMS_ERROR, "任务类型不合法");
        ThrowUtils.throwIf(StrUtil.isBlank(targetUrl), ErrorCode.PARAMS_ERROR, "目标站点地址不能为空");
        // 配额：每日任务上限
        ThrowUtils.throwIf(countTodayByOwner(userId) >= scriptProperties.getDevDailyQuotaPerUser(),
                ErrorCode.TOO_MANY_REQUEST_ERROR, "今日开发任务已达上限");
        // 并发：同一用户同时仅允许一个进行中任务
        ThrowUtils.throwIf(countActiveByOwner(userId) > 0,
                ErrorCode.TOO_MANY_REQUEST_ERROR, "你有正在进行的开发任务，请稍后再试");
        ScriptDevTask task = new ScriptDevTask();
        task.setTaskNo(generateUniqueTaskNo());
        task.setOwnerUserId(userId);
        task.setKind(kind.getValue());
        task.setTargetUrl(targetUrl.trim());
        task.setRequirement(StrUtil.trimToEmpty(requirement));
        task.setVisibility((visibility == null ? ScriptVisibilityEnum.PRIVATE : visibility).getValue());
        task.setStatus(ScriptDevTaskStatusEnum.QUEUED.getValue());
        task.setStage(ScriptDevTaskStatusEnum.QUEUED.getValue());
        task.setRoundNo(0);
        scriptDevTaskMapper.insert(task);
        log.info("script dev task created, taskNo={}, owner={}, kind={}", task.getTaskNo(), userId, kind.getValue());
        return task;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptDevTask getByTaskNo(String taskNo) {
        if (StrUtil.isBlank(taskNo)) {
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
    public IPage<ScriptDevTask> pageByOwner(long userId, long current, long pageSize) {
        return scriptDevTaskMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)),
                new LambdaQueryWrapper<ScriptDevTask>()
                        .eq(ScriptDevTask::getOwnerUserId, userId)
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
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markFailed(long id, String errorMessage) {
        ScriptDevTask update = new ScriptDevTask();
        update.setId(id);
        update.setStatus(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.FAILED.getValue());
        update.setErrorMessage(StrUtil.maxLength(StrUtil.trimToEmpty(errorMessage), ERROR_MESSAGE_MAX));
        updateUnlessCanceled(update);
    }

    /**
     * 状态推进时排除已取消任务：取消是终态，不允许后续 markRunning/Succeeded/Failed 覆盖
     */
    private void updateUnlessCanceled(ScriptDevTask update) {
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
        update.setErrorMessage(StrUtil.maxLength(StrUtil.trimToEmpty(reason), ERROR_MESSAGE_MAX));
        return scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue()));
    }

    @Override
    @Transactional(readOnly = true)
    public int countTodayByOwner(long userId) {
        LocalDateTime start = LocalDate.now().atStartOfDay();
        return Math.toIntExact(scriptDevTaskMapper.selectCount(new LambdaQueryWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getOwnerUserId, userId)
                .ge(ScriptDevTask::getCreateTime, start)));
    }

    @Override
    @Transactional(readOnly = true)
    public int countActiveByOwner(long userId) {
        return Math.toIntExact(scriptDevTaskMapper.selectCount(new LambdaQueryWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getOwnerUserId, userId)
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue())));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(long ownerUserId, long taskId) {
        ScriptDevTask task = scriptDevTaskMapper.selectById(taskId);
        // 水平越权防护：只能取消自己的任务
        if (task == null || !Objects.equals(task.getOwnerUserId(), ownerUserId)) {
            return false;
        }
        ScriptDevTask update = new ScriptDevTask();
        update.setId(taskId);
        update.setStatus(ScriptDevTaskStatusEnum.CANCELED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.CANCELED.getValue());
        // CAS：仅 QUEUED/RUNNING 可取消，避免并发下把已成功/已失败的任务覆盖为取消
        return scriptDevTaskMapper.update(update, new LambdaUpdateWrapper<ScriptDevTask>()
                .eq(ScriptDevTask::getId, taskId)
                .in(ScriptDevTask::getStatus,
                        ScriptDevTaskStatusEnum.QUEUED.getValue(),
                        ScriptDevTaskStatusEnum.RUNNING.getValue())) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean retry(long ownerUserId, long taskId) {
        ScriptDevTask task = scriptDevTaskMapper.selectById(taskId);
        // 水平越权防护：只能重跑自己的任务
        if (task == null || !Objects.equals(task.getOwnerUserId(), ownerUserId)) {
            return false;
        }
        ScriptDevTask update = new ScriptDevTask();
        update.setId(taskId);
        update.setStatus(ScriptDevTaskStatusEnum.QUEUED.getValue());
        update.setStage(ScriptDevTaskStatusEnum.QUEUED.getValue());
        update.setRoundNo(0);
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
        return ScriptDevTaskVO.builder()
                .id(task.getId())
                .taskNo(task.getTaskNo())
                .kind(task.getKind())
                .targetUrl(task.getTargetUrl())
                .visibility(task.getVisibility())
                .status(task.getStatus())
                .stage(task.getStage())
                .roundNo(task.getRoundNo())
                .errorMessage(task.getErrorMessage())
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
