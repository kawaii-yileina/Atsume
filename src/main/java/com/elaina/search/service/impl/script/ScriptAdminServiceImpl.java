package com.elaina.search.service.impl.script;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptRevisionEventTypeEnum;
import com.elaina.search.model.vo.script.ScriptRevisionDetailVO;
import com.elaina.search.model.vo.script.ScriptRevisionEventVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.script.doctor.review.ScriptReviewer;
import com.elaina.search.service.script.ScriptAdminService;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 脚本工坊管理端实现（A4.1 P5）：管理员为唯一放行闸门，AI 审核仅参考
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptAdminServiceImpl implements ScriptAdminService {

    private final ScriptRevisionService revisionService;

    private final ScriptSourceService sourceService;

    private final ScriptRegistry scriptRegistry;

    private final ScriptReviewer scriptReviewer;

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevisionVO> pageRevisions(long current, long pageSize, String status) {
        IPage<ScriptRevisionVO> page = revisionService.adminPage(current, pageSize, status)
                .convert(revisionService::toVo);
        page.setRecords(revisionService.enrich(page.getRecords()));
        return page;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevisionDetailVO getRevisionDetail(long revisionId) {
        ScriptRevision revision = revisionService.getById(revisionId);
        ThrowUtils.throwIf(revision == null, ErrorCode.NOT_FOUND_ERROR, "修订不存在");
        List<ScriptRevisionEventVO> events = revisionService.listEvents(revisionId).stream()
                .map(this::toEventVo)
                .toList();
        return ScriptRevisionDetailVO.builder()
                .revision(revisionService.enrich(revisionService.toVo(revision)))
                .events(events)
                .build();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ReviewVerdict aiReview(long revisionId) {
        ScriptRevision revision = revisionService.getById(revisionId);
        ThrowUtils.throwIf(revision == null, ErrorCode.NOT_FOUND_ERROR, "修订不存在");
        ThrowUtils.throwIf(StrUtil.isBlank(revision.getContent()), ErrorCode.PARAMS_ERROR, "修订内容为空");
        ThrowUtils.throwIf(!scriptReviewer.available(), ErrorCode.OPERATION_ERROR, "审核模型不可用");
        ReviewVerdict verdict = scriptReviewer.review(revision.getContent());
        ScriptRevision update = new ScriptRevision();
        update.setId(revisionId);
        update.setAiReviewStatus(verdict.safe() ? "SAFE" : "UNSAFE");
        update.setAiReviewJson(JsonUtils.toJson(verdict));
        revisionService.update(update);
        appendEvent(revisionId, revision.getRoundNo(), ScriptRevisionEventTypeEnum.AI_REVIEW,
                verdict.safe() ? "SAFE" : "UNSAFE", "本地触发 AI 复审", JsonUtils.toJson(verdict));
        return verdict;
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptSource> pageSources(long current, long pageSize, String status) {
        return sourceService.page(current, pageSize, status);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean disableSource(long sourceId) {
        ScriptSource source = sourceService.getById(sourceId);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        boolean ok = sourceService.disable(sourceId);
        if (ok) {
            appendSourceEvent(source, ScriptRevisionEventTypeEnum.DISABLE, "禁用脚本源: " + source.getScriptName());
            scriptRegistry.reload();
        }
        return ok;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean enableSource(long sourceId) {
        ScriptSource source = sourceService.getById(sourceId);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        boolean ok = sourceService.enable(sourceId);
        if (ok) {
            appendSourceEvent(source, ScriptRevisionEventTypeEnum.ENABLE, "启用脚本源: " + source.getScriptName());
            scriptRegistry.reload();
        }
        return ok;
    }

    private void appendSourceEvent(ScriptSource source,
                                   ScriptRevisionEventTypeEnum type, String summary) {
        if (source.getActiveRevisionId() != null) {
            appendEvent(source.getActiveRevisionId(), null, type, "OK", summary, null);
        }
    }

    private void appendEvent(long revisionId, Integer roundNo,
                             ScriptRevisionEventTypeEnum type, String status, String summary, String detailJson) {
        ScriptRevisionEvent event = new ScriptRevisionEvent();
        event.setRevisionId(revisionId);
        event.setRoundNo(roundNo);
        event.setEventType(type.getValue());
        event.setActor("SYSTEM");
        event.setStatus(status);
        event.setSummary(summary);
        event.setDetailJson(detailJson);
        revisionService.appendEvent(event);
    }

    private ScriptRevisionEventVO toEventVo(ScriptRevisionEvent event) {
        return ScriptRevisionEventVO.builder()
                .id(event.getId())
                .roundNo(event.getRoundNo())
                .eventType(event.getEventType())
                .actor(event.getActor())
                .status(event.getStatus())
                .summary(event.getSummary())
                .model(event.getModel())
                .durationMs(event.getDurationMs())
                .createTime(event.getCreateTime())
                .build();
    }
}
