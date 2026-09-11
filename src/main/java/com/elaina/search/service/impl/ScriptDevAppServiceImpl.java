package com.elaina.search.service.impl;

import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.entity.ScriptDevTask;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.vo.ScriptDevTaskVO;
import com.elaina.search.model.vo.ScriptRevisionVO;
import com.elaina.search.model.vo.ScriptSourceVO;
import com.elaina.search.script.ScriptRegistry;
import com.elaina.search.script.doctor.ScriptDevTaskRunner;
import com.elaina.search.service.ScriptDevAppService;
import com.elaina.search.service.ScriptDevTaskService;
import com.elaina.search.service.ScriptRevisionService;
import com.elaina.search.service.ScriptSourceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        // 异步执行：不阻塞接口返回，前端轮询任务状态
        devTaskRunner.submit(task.getId());
        return devTaskService.toVo(task);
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
        return revisionService.pageByOwner(userId, current, pageSize).convert(revisionService::toVo);
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevisionVO getRevision(long userId, long revisionId) {
        return revisionService.toVo(requireOwnRevision(userId, revisionId));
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
