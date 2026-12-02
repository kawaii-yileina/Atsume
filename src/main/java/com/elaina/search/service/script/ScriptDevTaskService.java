package com.elaina.search.service.script;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;

/**
 * 脚本开发任务服务（A4.1）：异步任务的创建、进度与配额
 *
 * @author elaina
 */
public interface ScriptDevTaskService {

    /**
     * 创建任务（生成对外任务号，初始 QUEUED）
     */
    ScriptDevTask createTask(ScriptDevKindEnum kind, String targetUrl,
                             String requirement, String sourceScriptName);

    ScriptDevTask getByTaskNo(String taskNo);

    ScriptDevTask getById(long id);

    IPage<ScriptDevTask> page(long current, long pageSize);

    /**
     * 置为执行中并推进阶段/轮次
     */
    void markRunning(long id, String stage, int roundNo);

    /**
     * 仅推进阶段/轮次（任务保持执行中）
     */
    void updateStage(long id, String stage, int roundNo);

    void markSucceeded(long id);

    /**
     * 置为“已产出但有未验证项”（例如分页找不到足够数据验证）。
     * 不阻断用户启用，只让界面明确标记未验证。
     */
    void markSucceededWithWarning(long id, String warningMessage);

    void markFailed(long id, String errorMessage);

    /**
     * 结束任务并写入续跑点：下次重试从 resumeNode 继续，复用 resumeRevisionId 的脚本
     */
    void markFailedWithResume(long id, String errorMessage, String resumeNode,
                              Long resumeRevisionId);

    /**
     * 清空续跑点（任务成功、重新生成或取消时调用）
     */
    void clearResumePoint(long id);

    /**
     * 进行中（QUEUED/RUNNING）的任务数（并发校验）
     */
    int countActive();

    /**
     * 取消任务（仅 QUEUED/RUNNING 可取消）
     */
    boolean cancel(long taskId);

    /**
     * 重新开始任务（仅 FAILED/CANCELED 终态可重跑）：重置为 QUEUED，复用原参数
     */
    boolean retry(long taskId);

    /**
     * 回收所有非终态任务（QUEUED/RUNNING → FAILED），用于应用启动清理上一进程遗留的僵尸任务
     *
     * @return 被回收的任务数
     */
    int failActiveTasks(String reason);

    ScriptDevTaskVO toVo(ScriptDevTask task);
}
