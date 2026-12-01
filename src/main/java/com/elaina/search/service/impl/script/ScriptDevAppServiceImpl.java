package com.elaina.search.service.impl.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.tx.AfterCommit;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.model.enums.ScriptDevTaskStatusEnum;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.model.vo.script.timeline.ScriptTaskTimelineVO;
import com.elaina.search.model.vo.script.timeline.ScriptTimelineEventVO;
import com.elaina.search.model.vo.script.timeline.ScriptTimelineRoundVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.model.ScriptTargetMatcher;
import com.elaina.search.script.doctor.ScriptDevTaskRunner;
import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 脚本工坊用户侧编排实现（A4.1 P4）。
 *
 * 桌面版单用户，任务、修订和脚本源都按本机范围处理。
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
    public ScriptDevTaskVO createTask(ScriptDevTaskCreateRequest request) {
        ScriptDevKindEnum kind = ScriptDevKindEnum.getEnumByValue(request.getKind());
        if (kind == null) {
            kind = ScriptDevKindEnum.NEW;
        }
        if (kind == ScriptDevKindEnum.FIX) {
            // 修复必须真的能定位到原脚本；否则模型会另起一个名字，用户看到的“修复”就变成新增。
            ThrowUtils.throwIf(!canResolveFixTarget(request), ErrorCode.PARAMS_ERROR,
                    "找不到要修复的脚本，请确认站点地址或从脚本源里选择后再试");
        } else {
            ThrowUtils.throwIf(StringUtils.isBlank(request.getTargetUrl()), ErrorCode.PARAMS_ERROR,
                    "请填写要接入的站点地址");
        }
        ScriptDevTask task = devTaskService.createTask(kind, request.getTargetUrl(),
                request.getRequirement(), request.getSourceScriptName());
        // 事务提交后再提交异步任务：否则工作线程在新连接里读不到未提交的任务行，
        // pipeline 会拿到 null 直接返回，任务永远停在 QUEUED（历史故障根因）
        submitAfterCommit(task.getId());
        return devTaskService.toVo(task);
    }

    /**
     * 修复任务是否真的能定位到原脚本：按名称或目标地址能在数据库源/注册表里找到即可。
     */
    private boolean canResolveFixTarget(ScriptDevTaskCreateRequest request) {
        String scriptName = StringUtils.trimToEmpty(request.getSourceScriptName());
        if (StringUtils.isNotBlank(scriptName)
                && (sourceService.getByName(scriptName) != null
                || scriptRegistry.getDefinition(scriptName) != null)) {
            return true;
        }
        String targetUrl = StringUtils.trimToEmpty(request.getTargetUrl());
        if (StringUtils.isBlank(targetUrl)) {
            return false;
        }
        boolean dbMatch = sourceService.listActive().stream()
                .anyMatch(source -> targetUrl.equals(source.getSourceUrl()));
        return dbMatch || StringUtils.isNotBlank(
                ScriptTargetMatcher.findScriptName(scriptRegistry.getDefinitions(), targetUrl));
    }

    /**
     * 在当前事务提交后提交异步执行；无事务上下文时直接提交。
     */
    private void submitAfterCommit(Long taskId) {
        AfterCommit.run(() -> devTaskRunner.submit(taskId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean cancel(long taskId) {
        boolean canceled = devTaskService.cancel(taskId);
        if (canceled) {
            log.info("script dev task canceled, taskId={}", taskId);
        }
        return canceled;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean retry(long taskId) {
        // 并发：同一时间仅允许一个进行中任务
        ThrowUtils.throwIf(devTaskService.countActive() > 0,
                ErrorCode.TOO_MANY_REQUEST_ERROR, "你有正在进行的开发任务，请稍后再试");
        boolean retried = devTaskService.retry(taskId);
        if (retried) {
            // 重置为 QUEUED 并提交执行，同样等事务提交后再提交异步任务
            submitAfterCommit(taskId);
            log.info("script dev task retried, taskId={}", taskId);
        }
        return retried;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptDevTaskVO getTask(String taskNo) {
        ScriptDevTask task = devTaskService.getByTaskNo(taskNo);
        ThrowUtils.throwIf(task == null, ErrorCode.NOT_FOUND_ERROR, "任务不存在");
        return devTaskService.toVo(task);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptDevTaskVO> listTasks(long current, long pageSize) {
        return devTaskService.page(current, pageSize).convert(devTaskService::toVo);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevisionVO> listRevisions(long current, long pageSize) {
        IPage<ScriptRevisionVO> page = revisionService.page(current, pageSize)
                .convert(revisionService::toVo);
        page.setRecords(revisionService.enrich(page.getRecords()));
        return page;
    }

    /**
     * 取任务的时间线。
     */
    @Override
    @Transactional(readOnly = true)
    public ScriptTaskTimelineVO getTaskTimeline(long taskId) {
        ScriptDevTask task = devTaskService.getById(taskId);
        ThrowUtils.throwIf(task == null, ErrorCode.NOT_FOUND_ERROR, "任务不存在");

        List<ScriptRevision> revisions = revisionService.listByTask(taskId);
        List<ScriptTimelineRoundVO> rounds = revisions.stream()
                .map(this::toTimelineRound)
                .toList();

        // 续跑点：节点标识收敛成枚举，修订 id 反查轮次，前端不用再自己推算
        ScriptPipelineNodeId resumeNode = ScriptPipelineNodeId.fromName(task.getResumeNode());
        String resumeNodeText = resumeNode == null ? "" : resumeNode.getDisplayName();
        Long resumeRevisionId = task.getResumeRevisionId();
        Integer resumeRoundNo = resumeRevisionId == null ? null : revisions.stream()
                .filter(revision -> resumeRevisionId.equals(revision.getId()))
                .map(ScriptRevision::getRoundNo)
                .findFirst()
                .orElse(null);

        String conclusionCode;
        String conclusionText;
        String nextAction;
        String status = StringUtils.defaultIfBlank(task.getStatus(), "");
        if (ScriptDevTaskStatusEnum.SUCCEEDED.getValue().equals(status)) {
            conclusionCode = "READY";
            conclusionText = "可以启用";
            nextAction = "点「启用」即可生效，回索引页就能搜到。";
        } else if (ScriptDevTaskStatusEnum.SUCCEEDED_WITH_WARNING.getValue().equals(status)) {
            conclusionCode = "READY_WITH_WARNING";
            conclusionText = "可以启用，但分页未验证";
            String warning = StringUtils.trimToEmpty(task.getErrorMessage());
            String warningText = warning.contains("分页")
                    ? warning
                    : "分页未验证：" + StringUtils.defaultIfBlank(warning, "没有找到能翻页的关键词");
            nextAction = warningText + "。可以直接启用，下次真实搜索时会再次尝试验证。";
        } else if (ScriptDevTaskStatusEnum.FAILED.getValue().equals(status)) {
            conclusionCode = "FAILED";
            if (StringUtils.isNotBlank(resumeNodeText)) {
                int resumeRound = resumeRoundNo == null
                        ? Math.max(task.getRoundNo() == null ? 0 : task.getRoundNo(), 1)
                        : resumeRoundNo;
                conclusionText = "失败，可从「" + resumeNodeText + "」续跑";
                nextAction = StringUtils.defaultIfBlank(task.getErrorMessage(), "本轮没有通过")
                        + " 点「续跑」会从「" + resumeNodeText + "」继续，复用第 "
                        + resumeRound + " 轮脚本，不会重新生成。";
            } else {
                conclusionText = "没有解决";
                nextAction = StringUtils.defaultIfBlank(task.getErrorMessage(),
                        "可以重新发起任务，或在需求里补充具体现象。");
            }
        } else if (ScriptDevTaskStatusEnum.CANCELED.getValue().equals(status)) {
            conclusionCode = "CANCELED";
            conclusionText = "已取消";
            nextAction = "需要时重新发起任务。";
        } else {
            conclusionCode = "RUNNING";
            int currentRound = Math.max(task.getRoundNo() == null ? 0 : task.getRoundNo(), 1);
            if (StringUtils.isNotBlank(resumeNodeText)) {
                conclusionText = "正在续跑";
                nextAction = "第 " + currentRound + " 轮 · " + stageText(task.getStage())
                        + "，不会重新生成脚本。";
            } else {
                conclusionText = "正在处理";
                nextAction = "第 " + currentRound + " 轮 · " + stageText(task.getStage());
            }
        }

        ScriptRevision latest = revisions.isEmpty() ? null : revisions.get(revisions.size() - 1);
        return ScriptTaskTimelineVO.builder()
                .taskId(task.getId())
                .taskNo(task.getTaskNo())
                .scriptName(latest == null ? task.getSourceScriptName() : latest.getScriptName())
                .status(status)
                .stage(task.getStage())
                .roundNo(task.getRoundNo())
                .resumeNode(task.getResumeNode())
                .resumeNodeText(resumeNodeText)
                .resumeRevisionId(resumeRevisionId)
                .resumeRoundNo(resumeRoundNo)
                .conclusionCode(conclusionCode)
                .conclusionText(conclusionText)
                .nextAction(nextAction)
                .rounds(rounds)
                .updateTime(task.getUpdateTime())
                .build();
    }

    private ScriptTimelineRoundVO toTimelineRound(ScriptRevision revision) {
        List<ScriptTimelineEventVO> events = revisionService.listEvents(revision.getId()).stream()
                .map(this::toTimelineEvent)
                .toList();
        ScriptRevisionStatusEnum revisionStatus =
                ScriptRevisionStatusEnum.getEnumByValue(revision.getStatus());
        String statusText = revisionStatus == null ? revision.getStatus() : revisionStatus.getText();
        String conclusionText = statusText;
        if (ScriptRevisionStatusEnum.READY_TO_APPLY.getValue().equals(revision.getStatus())
                || ScriptRevisionStatusEnum.APPLIED.getValue().equals(revision.getStatus())) {
            // 没有分页状态时不能声称分页已验证，避免误报通过。
            conclusionText = "PASS".equals(revision.getPaginationStatus())
                    ? "全部检查通过，分页也验证过"
                    : "全部检查通过，分页未验证";
        }
        return ScriptTimelineRoundVO.builder()
                .roundNo(revision.getRoundNo())
                .revisionId(revision.getId())
                .revisionStatus(revision.getStatus())
                .revisionStatusText(statusText)
                .paginationStatus(revision.getPaginationStatus())
                .conclusionText(conclusionText)
                .events(events)
                .build();
    }

    private ScriptTimelineEventVO toTimelineEvent(ScriptRevisionEvent event) {
        ScriptRevisionEventTypeEnum type = ScriptRevisionEventTypeEnum.getEnumByValue(event.getEventType());
        return ScriptTimelineEventVO.builder()
                .id(event.getId())
                .eventType(event.getEventType())
                .eventTypeText(type == null ? event.getEventType() : type.getText())
                .status(event.getStatus())
                .summary(event.getSummary())
                .detailJson(event.getDetailJson())
                .model(event.getModel())
                .tokens(event.getTokens())
                .tokensInput(event.getTokensInput())
                .tokensOutput(event.getTokensOutput())
                .tokensCacheRead(event.getTokensCacheRead())
                .tokensCacheWrite(event.getTokensCacheWrite())
                .durationMs(event.getDurationMs())
                .createTime(event.getCreateTime())
                .build();
    }

    /**
     * 阶段中文名：时间线在收到第一条事件前也要能说清当前在做什么。
     */
    private String stageText(String stage) {
        if (stage == null) {
            return "准备中";
        }
        // 阶段值直接落库为节点标识，先收敛成枚举再映射文案，避免这里再维护一份字符串
        ScriptPipelineNodeId nodeId = ScriptPipelineNodeId.fromName(stage);
        if (nodeId != null) {
            return switch (nodeId) {
                case GENERATE -> "正在生成脚本";
                case STATIC -> "正在检查代码";
                case AI_REVIEW -> "正在安全审核";
                case TEST -> "正在试运行";
                case PAGINATION -> "正在检查翻页";
                case QUALITY -> "正在检查内容质量";
            };
        }
        return switch (stage) {
            case "SUCCEEDED" -> "已完成";
            case "SUCCEEDED_WITH_WARNING" -> "已完成（有未验证项）";
            case "FAILED" -> "失败";
            case "CANCELED" -> "已取消";
            default -> "准备中";
        };
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevisionVO getRevision(long revisionId) {
        return revisionService.enrich(revisionService.toVo(requireRevision(revisionId)));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean apply(long revisionId) {
        ScriptRevision revision = requireRevision(revisionId);
        ThrowUtils.throwIf(!ScriptRevisionStatusEnum.READY_TO_APPLY.getValue().equals(revision.getStatus()),
                ErrorCode.PARAMS_ERROR, "当前修订不可启用（需为待启用状态）");
        sourceService.applyRevision(revision);
        revisionService.updateStatus(revisionId, ScriptRevisionStatusEnum.APPLIED);
        // 热重载：脚本源立即生效，可直接搜索。必须等事务提交后再重载，
        // 否则后续语句回滚时注册表会留下数据库里不存在的脚本。
        AfterCommit.run(scriptRegistry::reload);
        log.info("script revision applied, revisionId={}, scriptName={}",
                revisionId, revision.getScriptName());
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteRevision(long revisionId) {
        ScriptRevision revision = requireRevision(revisionId);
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
    public List<ScriptSourceVO> listSources() {
        return sourceService.toVoList(sourceService.listActive());
    }

    private ScriptRevision requireRevision(long revisionId) {
        ScriptRevision revision = revisionService.getById(revisionId);
        ThrowUtils.throwIf(revision == null, ErrorCode.NOT_FOUND_ERROR, "修订不存在");
        return revision;
    }
}
