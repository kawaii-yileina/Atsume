package com.elaina.search.service.impl;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.mapper.ScriptRevisionEventMapper;
import com.elaina.search.mapper.ScriptRevisionMapper;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.entity.ScriptRevisionEvent;
import com.elaina.search.model.enums.ScriptRevisionStatusEnum;
import com.elaina.search.model.vo.ScriptRevisionVO;
import com.elaina.search.service.ScriptRevisionService;

import cn.hutool.core.util.StrUtil;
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
    public IPage<ScriptRevision> pageByOwner(long userId, long current, long pageSize) {
        return scriptRevisionMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)),
                new LambdaQueryWrapper<ScriptRevision>()
                        .eq(ScriptRevision::getOwnerUserId, userId)
                        .orderByDesc(ScriptRevision::getId));
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptRevision> adminPage(long current, long pageSize, String status) {
        LambdaQueryWrapper<ScriptRevision> wrapper = new LambdaQueryWrapper<ScriptRevision>()
                .orderByDesc(ScriptRevision::getId);
        if (StrUtil.isNotBlank(status)) {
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
                .qualityStatus(revision.getQualityStatus())
                .qualityReport(revision.getQualityJson())
                .createTime(revision.getCreateTime())
                .build();
    }

    @Override
    public List<ScriptRevisionVO> toVoList(List<ScriptRevision> revisions) {
        return revisions == null ? List.of() : revisions.stream().map(this::toVo).toList();
    }
}
