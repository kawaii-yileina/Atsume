package com.elaina.search.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.ScriptDevTask;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.ScriptDevTaskVO;

/**
 * 脚本开发任务服务（A4.1）：异步任务的创建、进度与配额
 *
 * @author elaina
 */
public interface ScriptDevTaskService {

    /**
     * 创建任务（生成对外任务号，初始 QUEUED）
     */
    ScriptDevTask createTask(long userId, ScriptDevKindEnum kind, String targetUrl,
                             String requirement, ScriptVisibilityEnum visibility);

    ScriptDevTask getByTaskNo(String taskNo);

    ScriptDevTask getById(long id);

    IPage<ScriptDevTask> pageByOwner(long userId, long current, long pageSize);

    /**
     * 置为执行中并推进阶段/轮次
     */
    void markRunning(long id, String stage, int roundNo);

    /**
     * 仅推进阶段/轮次（任务保持执行中）
     */
    void updateStage(long id, String stage, int roundNo);

    void markSucceeded(long id);

    void markFailed(long id, String errorMessage);

    /**
     * 该用户当日已创建任务数（配额校验）
     */
    int countTodayByOwner(long userId);

    /**
     * 该用户进行中（QUEUED/RUNNING）的任务数（并发校验）
     */
    int countActiveByOwner(long userId);

    /**
     * 取消任务（仅本人，且仅 QUEUED/RUNNING 可取消）
     */
    boolean cancel(long ownerUserId, long taskId);

    ScriptDevTaskVO toVo(ScriptDevTask task);
}
