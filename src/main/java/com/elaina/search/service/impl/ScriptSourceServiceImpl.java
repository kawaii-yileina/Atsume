package com.elaina.search.service.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.ScriptSourceMapper;
import com.elaina.search.model.entity.ScriptDevTask;
import com.elaina.search.model.entity.ScriptRevision;
import com.elaina.search.model.entity.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.ScriptSourceVO;
import com.elaina.search.script.ScriptMeta;
import com.elaina.search.script.ScriptMetaParser;
import com.elaina.search.service.ScriptDevTaskService;
import com.elaina.search.service.ScriptSourceService;
import com.elaina.search.utils.JsonUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 生效脚本源实现（A4.1）
 * <p>可见性规则：内置源 owner 为 NULL 且 PUBLIC；AI 新源默认 PRIVATE；
 * 已存在源在 apply 时沿用原可见性，杜绝"私有化公开源"。</p>
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptSourceServiceImpl implements ScriptSourceService {

    private final ScriptSourceMapper scriptSourceMapper;

    private final ScriptDevTaskService devTaskService;

    @Override
    @Transactional(readOnly = true)
    public List<ScriptSource> listActive() {
        return scriptSourceMapper.selectList(new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getStatus, ScriptSourceStatusEnum.ACTIVE.getValue()));
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSource getByName(String scriptName) {
        if (StrUtil.isBlank(scriptName)) {
            return null;
        }
        return scriptSourceMapper.selectOne(new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getScriptName, scriptName));
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSource getById(long id) {
        return scriptSourceMapper.selectById(id);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptSource> listVisibleTo(Long userId) {
        LambdaQueryWrapper<ScriptSource> wrapper = new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getStatus, ScriptSourceStatusEnum.ACTIVE.getValue());
        if (userId == null) {
            wrapper.eq(ScriptSource::getVisibility, ScriptVisibilityEnum.PUBLIC.getValue());
        } else {
            wrapper.and(q -> q.eq(ScriptSource::getVisibility, ScriptVisibilityEnum.PUBLIC.getValue())
                    .or().eq(ScriptSource::getOwnerUserId, userId));
        }
        wrapper.orderByDesc(ScriptSource::getCreateTime);
        return scriptSourceMapper.selectList(wrapper);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<ScriptSource> adminPage(long current, long pageSize, String visibility, String status) {
        LambdaQueryWrapper<ScriptSource> wrapper = new LambdaQueryWrapper<ScriptSource>()
                .orderByDesc(ScriptSource::getCreateTime);
        if (StrUtil.isNotBlank(visibility)) {
            wrapper.eq(ScriptSource::getVisibility, visibility);
        }
        if (StrUtil.isNotBlank(status)) {
            wrapper.eq(ScriptSource::getStatus, status);
        }
        return scriptSourceMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptSource applyRevision(ScriptRevision revision, ScriptVisibilityEnum requestedVisibility) {
        ThrowUtils.throwIf(revision == null || StrUtil.isBlank(revision.getScriptName()),
                ErrorCode.PARAMS_ERROR, "修订版本不合法");
        ScriptMeta meta = ScriptMetaParser.parse(revision.getContent());
        ThrowUtils.throwIf(meta == null || StrUtil.isBlank(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本缺少 nexus-script 元数据");
        ThrowUtils.throwIf(SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null,
                ErrorCode.PARAMS_ERROR, "脚本 searchType 非法");

        ScriptSource existing = getByName(revision.getScriptName());
        boolean creating = existing == null;
        if (!creating) {
            // 名称冲突防护：只允许覆盖"同一归属者"的源；内置源(owner=null)与他人源一律拒绝，
            // 否则可借同名修订越权覆盖他人/公开源内容（供应链投毒）
            ThrowUtils.throwIf(!Objects.equals(existing.getOwnerUserId(), revision.getOwnerUserId()),
                    ErrorCode.NO_AUTH_ERROR, "脚本名已被占用（非本人脚本源），请更换脚本名");
        }
        ScriptSource source = creating ? new ScriptSource() : existing;
        source.setScriptName(revision.getScriptName());
        source.setSearchType(meta.getSearchType());
        source.setDisplayName(meta.getDisplayName());
        source.setDescription(meta.getDescription());
        source.setContent(revision.getContent());
        source.setRequiresAuth(meta.isRequiresAuth());
        source.setAllowedHosts(meta.getAllowedHosts() == null ? null : JsonUtils.toJson(meta.getAllowedHosts()));
        source.setFilters(meta.getFilters() == null ? null : JsonUtils.toJson(meta.getFilters()));
        source.setActiveRevisionId(revision.getId());
        source.setStatus(ScriptSourceStatusEnum.ACTIVE.getValue());
        // 持久化目标站点地址：FIX 任务按 targetUrl 匹配既有源（resolveNameHint）依赖它
        if (StrUtil.isBlank(source.getSourceUrl()) && revision.getTaskId() != null) {
            ScriptDevTask task = devTaskService.getById(revision.getTaskId());
            if (task != null && StrUtil.isNotBlank(task.getTargetUrl())) {
                source.setSourceUrl(task.getTargetUrl());
            }
        }
        if (creating) {
            ScriptVisibilityEnum visibility = requestedVisibility == null
                    ? ScriptVisibilityEnum.PRIVATE : requestedVisibility;
            source.setOwnerUserId(revision.getOwnerUserId());
            source.setVisibility(visibility.getValue());
            source.setFailureCount(0);
            scriptSourceMapper.insert(source);
        } else {
            // 归属校验已通过：ADMIN 放行可将其提升为公开；用户 apply 不回退既有公开可见性
            if (ScriptVisibilityEnum.PUBLIC.equals(requestedVisibility)) {
                source.setVisibility(ScriptVisibilityEnum.PUBLIC.getValue());
            }
            scriptSourceMapper.updateById(source);
        }
        log.info("script source applied, name={}, visibility={}, revisionId={}, creating={}",
                source.getScriptName(), source.getVisibility(), revision.getId(), creating);
        return source;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean disable(long id) {
        return updateStatus(id, ScriptSourceStatusEnum.DISABLED);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean enable(long id) {
        return updateStatus(id, ScriptSourceStatusEnum.ACTIVE);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markReloaded(String scriptName) {
        if (StrUtil.isBlank(scriptName)) {
            return;
        }
        ScriptSource update = new ScriptSource();
        update.setFailureCount(0);
        update.setLastReloadTime(LocalDateTime.now());
        scriptSourceMapper.update(update, new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getScriptName, scriptName));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void recordFailure(String scriptName, int failureCount) {
        if (StrUtil.isBlank(scriptName)) {
            return;
        }
        ScriptSource update = new ScriptSource();
        update.setFailureCount(failureCount);
        scriptSourceMapper.update(update, new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getScriptName, scriptName));
    }

    @Override
    public ScriptSourceVO toVo(ScriptSource source) {
        if (source == null) {
            return null;
        }
        return ScriptSourceVO.builder()
                .id(source.getId())
                .scriptName(source.getScriptName())
                .searchType(source.getSearchType())
                .displayName(source.getDisplayName())
                .description(source.getDescription())
                .sourceUrl(source.getSourceUrl())
                .ownerUserId(source.getOwnerUserId())
                .visibility(source.getVisibility())
                .status(source.getStatus())
                .requiresAuth(source.getRequiresAuth())
                .failureCount(source.getFailureCount())
                .lastReloadTime(source.getLastReloadTime())
                .createTime(source.getCreateTime())
                .build();
    }

    @Override
    public List<ScriptSourceVO> toVoList(List<ScriptSource> sources) {
        return sources == null ? List.of() : sources.stream().map(this::toVo).toList();
    }

    private boolean updateStatus(long id, ScriptSourceStatusEnum status) {
        ScriptSource source = scriptSourceMapper.selectById(id);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        ScriptSource update = new ScriptSource();
        update.setId(id);
        update.setStatus(status.getValue());
        return scriptSourceMapper.updateById(update) > 0;
    }
}
