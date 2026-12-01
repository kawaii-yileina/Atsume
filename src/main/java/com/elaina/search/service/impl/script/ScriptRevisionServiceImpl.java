package com.elaina.search.service.impl.script;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.mapper.script.ScriptDevTaskMapper;
import com.elaina.search.mapper.script.ScriptRevisionEventMapper;
import com.elaina.search.mapper.script.ScriptRevisionMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.utils.text.JsonUtils;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 脚本修订版本实现（A4.1）：append-only 落库 + 审计事件
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptRevisionServiceImpl implements ScriptRevisionService {

    /**
     * 进入新一轮时会被取代的非终态集合
     */
    private static final List<String> NON_TERMINAL_STATUSES = List.of(
            ScriptRevisionStatusEnum.DRAFT.getValue(),
            ScriptRevisionStatusEnum.STATIC_FAILED.getValue(),
            ScriptRevisionStatusEnum.AI_REJECTED.getValue(),
            ScriptRevisionStatusEnum.TEST_FAILED.getValue(),
            ScriptRevisionStatusEnum.QUALITY_FAILED.getValue(),
            ScriptRevisionStatusEnum.READY_TO_APPLY.getValue(),
            ScriptRevisionStatusEnum.PENDING_ADMIN.getValue());

    private final ScriptRevisionMapper scriptRevisionMapper;

    private final ScriptRevisionEventMapper scriptRevisionEventMapper;

    private final ScriptDevTaskMapper scriptDevTaskMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptRevision create(ScriptRevision revision) {
        scriptRevisionMapper.insert(revision);
        return revision;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevision getById(long id) {
        return scriptRevisionMapper.selectById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptRevision> listByTask(long taskId) {
        return scriptRevisionMapper.selectList(new LambdaQueryWrapper<ScriptRevision>()
                .eq(ScriptRevision::getTaskId, taskId)
                .orderByAsc(ScriptRevision::getRoundNo)
                .orderByAsc(ScriptRevision::getId));
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevision getLatestByTask(long taskId) {
        List<ScriptRevision> rows = scriptRevisionMapper.selectList(new LambdaQueryWrapper<ScriptRevision>()
                .eq(ScriptRevision::getTaskId, taskId)
                .orderByDesc(ScriptRevision::getId)
                .last("limit 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevision> page(long current, long pageSize) {
        return adminPage(current, pageSize, null);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevision> adminPage(long current, long pageSize, String status) {
        LambdaQueryWrapper<ScriptRevision> wrapper = new LambdaQueryWrapper<ScriptRevision>()
                .orderByDesc(ScriptRevision::getId);
        if (StringUtils.isNotBlank(status)) {
            wrapper.eq(ScriptRevision::getStatus, status);
        }
        return scriptRevisionMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(long id, ScriptRevisionStatusEnum status) {
        ScriptRevision update = new ScriptRevision();
        update.setId(id);
        update.setStatus(status.getValue());
        scriptRevisionMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ScriptRevision revision) {
        scriptRevisionMapper.updateById(revision);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(long id) {
        return scriptRevisionMapper.deleteById(id) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void supersedePrevious(long taskId, long exceptRevisionId) {
        ScriptRevision update = new ScriptRevision();
        update.setStatus(ScriptRevisionStatusEnum.SUPERSEDED.getValue());
        scriptRevisionMapper.update(update, new LambdaQueryWrapper<ScriptRevision>()
                .eq(ScriptRevision::getTaskId, taskId)
                .ne(ScriptRevision::getId, exceptRevisionId)
                .in(ScriptRevision::getStatus, NON_TERMINAL_STATUSES));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void appendEvent(ScriptRevisionEvent event) {
        scriptRevisionEventMapper.insert(event);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateEvent(ScriptRevisionEvent event) {
        scriptRevisionEventMapper.updateById(event);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptRevisionEvent> listEvents(long revisionId) {
        return scriptRevisionEventMapper.selectList(new LambdaQueryWrapper<ScriptRevisionEvent>()
                .eq(ScriptRevisionEvent::getRevisionId, revisionId)
                .orderByAsc(ScriptRevisionEvent::getId));
    }

    @Override
    public ScriptRevisionVO toVo(ScriptRevision revision) {
        if (revision == null) {
            return null;
        }
        return ScriptRevisionVO.builder()
                .id(revision.getId())
                .taskId(revision.getTaskId())
                .scriptName(revision.getScriptName())
                .kind(revision.getKind())
                .roundNo(revision.getRoundNo())
                .status(revision.getStatus())
                .content(revision.getContent())
                .metaJson(revision.getMetaJson())
                .staticStatus(revision.getStaticStatus())
                .staticReport(revision.getStaticJson())
                .aiReviewStatus(revision.getAiReviewStatus())
                .aiReviewReport(revision.getAiReviewJson())
                .testStatus(revision.getTestStatus())
                .testReport(revision.getTestJson())
                .paginationStatus(revision.getPaginationStatus())
                .paginationReport(revision.getPaginationJson())
                .qualityStatus(revision.getQualityStatus())
                .qualityReport(revision.getQualityJson())
                .createTime(revision.getCreateTime())
                .build();
    }

    @Override
    public List<ScriptRevisionVO> toVoList(List<ScriptRevision> revisions) {
        return revisions == null ? List.of() : revisions.stream().map(this::toVo).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptRevisionVO enrich(ScriptRevisionVO vo) {
        if (vo == null) {
            return null;
        }
        return enrich(List.of(vo)).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptRevisionVO> enrich(List<ScriptRevisionVO> vos) {
        if (vos == null || vos.isEmpty()) {
            return vos == null ? List.of() : vos;
        }
        List<Long> taskIds = vos.stream()
                .map(ScriptRevisionVO::getTaskId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, ScriptDevTask> tasks = taskIds.isEmpty() ? Map.of()
                : scriptDevTaskMapper.selectBatchIds(taskIds).stream()
                        .collect(Collectors.toMap(ScriptDevTask::getId, Function.identity()));
        return vos.stream().map(vo -> {
            ScriptDevTask task = vo.getTaskId() == null ? null : tasks.get(vo.getTaskId());
            return vo.toBuilder()
                    .taskNo(task == null ? null : task.getTaskNo())
                    .targetUrl(task == null ? null : task.getTargetUrl())
                    .displayName(resolveDisplayName(vo))
                    .build();
        }).toList();
    }

    /**
     * 展示名：优先取修订元数据里的 displayName，缺失时回退脚本名
     */
    private String resolveDisplayName(ScriptRevisionVO vo) {
        if (StringUtils.isNotBlank(vo.getMetaJson())) {
            try {
                com.fasterxml.jackson.databind.JsonNode node = JsonUtils.readTree(vo.getMetaJson());
                if (node != null) {
                    String displayName = node.path("displayName").asText("");
                    if (StringUtils.isNotBlank(displayName)) {
                        return displayName;
                    }
                }
            } catch (RuntimeException ignored) {
                // 元数据非法时不影响列表展示
            }
        }
        return vo.getScriptName();
    }
}
