package com.elaina.search.service.impl.script;

import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.ScriptDevTaskRunner;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 脚本工坊用户侧编排实现（A4.1 P4）
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptDevAppServiceImpl implements ScriptDevAppService {

    private final ScriptDevTaskService devTaskService;

    private final ScriptRevisionService revisionService;

    private final ScriptSourceService sourceService;

    private final ScriptRegistry scriptRegistry;

    private final ScriptDevTaskRunner devTaskRunner;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptDevTaskVO createTask(long userId, ScriptDevTaskCreateRequest request) {
        ScriptDevKindEnum kind = ScriptDevKindEnum.getEnumByValue(request.getKind());
        if (kind == null) {
            kind = ScriptDevKindEnum.NEW;
        }
        ScriptVisibilityEnum visibility = ScriptVisibilityEnum.getEnumByValue(request.getVisibility());
        if (visibility == null) {
            visibility = ScriptVisibilityEnum.PRIVATE;
        }
        ScriptDevTask task = devTaskService.createTask(userId, kind, request.getTargetUrl(),
                request.getRequirement(), visibility);
        // 事务提交后再提交异步任务：否则工作线程在新连接里读不到未提交的任务行，
        // pipeline 会拿到 null 直接返回，任务永远停在 QUEUED（历史故障根因）
        submitAfterCommit(task.getId());
        return devTaskService.toVo(task);
    }

    /**
     * 在当前事务提交后提交异步执行；无事务上下文时直接提交
     */
    private void submitAfterCommit(Long taskId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    devTaskRunner.submit(taskId);
                }
            });
        } else {
            devTaskRunner.submit(taskId);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(long userId, long taskId) {
        boolean canceled = devTaskService.cancel(userId, taskId);
        if (canceled) {
            log.info("script dev task canceled, userId={}, taskId={}", userId, taskId);
        }
        return canceled;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean retry(long userId, long taskId) {
        // 并发：同一用户同时仅允许一个进行中任务
        ThrowUtils.throwIf(devTaskService.countActiveByOwner(userId) > 0,
                ErrorCode.TOO_MANY_REQUEST_ERROR, "你有正在进行的开发任务，请稍后再试");
        boolean retried = devTaskService.retry(userId, taskId);
        if (retried) {
            // 重置为 QUEUED 并提交执行，同样等事务提交后再提交异步任务
            submitAfterCommit(taskId);
            log.info("script dev task retried, userId={}, taskId={}", userId, taskId);
        }
        return retried;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptDevTaskVO getTask(long userId, String taskNo) {
        ScriptDevTask task = devTaskService.getByTaskNo(taskNo);
        ThrowUtils.throwIf(task == null || !Objects.equals(task.getOwnerUserId(), userId),
                ErrorCode.NOT_FOUND_ERROR, "任务不存在");
        return devTaskService.toVo(task);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptDevTaskVO> listTasks(long userId, long current, long pageSize) {
        return devTaskService.pageByOwner(userId, current, pageSize).convert(devTaskService::toVo);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevisionVO> listRevisions(long userId, long current, long pageSize) {
        IPage<ScriptRevisionVO> page = revisionService.pageByOwner(userId, current, pageSize)
                .convert(revisionService::toVo);
        page.setRecords(revisionService.enrich(page.getRecords()));
        return page;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevisionVO getRevision(long userId, long revisionId) {
        return revisionService.enrich(revisionService.toVo(requireOwnRevision(userId, revisionId)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean apply(long userId, long revisionId) {
        ScriptRevision revision = requireOwnRevision(userId, revisionId);
        ThrowUtils.throwIf(!ScriptRevisionStatusEnum.READY_TO_APPLY.getValue().equals(revision.getStatus()),
                ErrorCode.PARAMS_ERROR, "当前修订不可启用（需为待启用状态）");
        sourceService.applyRevision(revision, ScriptVisibilityEnum.PRIVATE);
        revisionService.updateStatus(revisionId, ScriptRevisionStatusEnum.APPLIED);
        // 热重载：私有源立即对本人可见可搜
        scriptRegistry.reload();
        log.info("script revision applied, userId={}, revisionId={}, scriptName={}",
                userId, revisionId, revision.getScriptName());
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean requestPublic(long userId, long revisionId) {
        ScriptRevision revision = requireOwnRevision(userId, revisionId);
        ThrowUtils.throwIf(!ScriptRevisionStatusEnum.READY_TO_APPLY.getValue().equals(revision.getStatus()),
                ErrorCode.PARAMS_ERROR, "仅待启用的私有修订可申请公开");
        revisionService.updateStatus(revisionId, ScriptRevisionStatusEnum.PENDING_ADMIN);
        log.info("script revision requested public, userId={}, revisionId={}", userId, revisionId);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteRevision(long userId, long revisionId) {
        ScriptRevision revision = requireOwnRevision(userId, revisionId);
        ThrowUtils.throwIf(ScriptRevisionStatusEnum.APPLIED.getValue().equals(revision.getStatus()),
                ErrorCode.OPERATION_ERROR, "已生效的修订不可删除");
        // 任务进行中禁止删除其修订：否则流水线后续回写命中 0 行，
        // 会出现"任务标记成功但无可用修订"的悬挂状态
        if (revision.getTaskId() != null) {
            ScriptDevTask task = devTaskService.getById(revision.getTaskId());
            ThrowUtils.throwIf(task != null
                            && (ScriptDevTaskStatusEnum.QUEUED.getValue().equals(task.getStatus())
                            || ScriptDevTaskStatusEnum.RUNNING.getValue().equals(task.getStatus())),
                    ErrorCode.OPERATION_ERROR, "任务进行中，暂不可删除该修订");
        }
        return revisionService.delete(revisionId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptSourceVO> listSources(Long userId) {
        return sourceService.toVoList(sourceService.listVisibleTo(userId));
    }

    /**
     * 取本人修订（水平越权防护）
     */
    private ScriptRevision requireOwnRevision(long userId, long revisionId) {
        ScriptRevision revision = revisionService.getById(revisionId);
        ThrowUtils.throwIf(revision == null || !Objects.equals(revision.getOwnerUserId(), userId),
                ErrorCode.NOT_FOUND_ERROR, "修订不存在");
        return revision;
    }
}
