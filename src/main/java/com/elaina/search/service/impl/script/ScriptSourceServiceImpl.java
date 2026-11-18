package com.elaina.search.service.impl.script;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.script.ScriptSourceMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.utils.text.JsonUtils;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 生效脚本源实现（A4.1）
 * 可见性规则：内置源 owner 为 NULL 且 PUBLIC；AI 新源默认 PRIVATE；
 * 已存在源在 apply 时沿用原可见性，杜绝"私有化公开源"。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptSourceServiceImpl implements ScriptSourceService {

    private static final Pattern META_PATTERN =
            Pattern.compile("/\\*\\s*nexus-script\\s*(\\{.*?})\\s*\\*/", Pattern.DOTALL);

    private final ScriptSourceMapper scriptSourceMapper;

    private final ScriptDevTaskService devTaskService;

    private final ScriptStaticAnalyzer staticAnalyzer;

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
    public boolean updateStatus(long id, long userId, boolean admin, ScriptSourceStatusEnum status) {
        ScriptSource source = requireEditable(id, userId, admin);
        ThrowUtils.throwIf(status == null, ErrorCode.PARAMS_ERROR, "脚本源状态非法");
        ScriptSource update = new ScriptSource();
        update.setId(id);
        update.setStatus(status.getValue());
        boolean updated = scriptSourceMapper.updateById(update) > 0;
        if (updated) {
            log.info("script source status changed, name={}, status={}, userId={}, admin={}",
                    source.getScriptName(), status.getValue(), userId, admin);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(long id, long userId, boolean admin) {
        ScriptSource source = requireEditable(id, userId, admin);
        boolean deleted = scriptSourceMapper.deleteById(id) > 0;
        if (deleted) {
            log.info("script source deleted, name={}, id={}, userId={}, admin={}",
                    source.getScriptName(), id, userId, admin);
        }
        return deleted;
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
        ScriptMeta meta = ScriptMetaParser.parse(source.getContent());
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
                .imageProxy(meta == null ? null : meta.getImageProxy())
                .imageProxyHosts(meta == null ? null : meta.getImageProxyHosts())
                .failureCount(source.getFailureCount())
                .lastReloadTime(source.getLastReloadTime())
                .createTime(source.getCreateTime())
                .build();
    }

    @Override
    public List<ScriptSourceVO> toVoList(List<ScriptSource> sources) {
        return sources == null ? List.of() : sources.stream().map(this::toVo).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateImageProxyHosts(long id, long userId, boolean admin,
                                         List<String> imageProxyHosts) {
        ScriptSource source = scriptSourceMapper.selectById(id);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        ThrowUtils.throwIf(!admin && !Objects.equals(source.getOwnerUserId(), userId),
                ErrorCode.NO_AUTH_ERROR, "只能修改自己的脚本源");
        ScriptMeta meta = ScriptMetaParser.parse(source.getContent());
        ThrowUtils.throwIf(meta == null, ErrorCode.PARAMS_ERROR, "脚本缺少 nexus-script 元数据");
        List<String> allowedHosts = meta.getAllowedHosts() == null ? List.of() : meta.getAllowedHosts();
        List<String> normalized = new ArrayList<>();
        if (imageProxyHosts != null) {
            for (String raw : imageProxyHosts) {
                if (StrUtil.isBlank(raw)) {
                    continue;
                }
                String entry = raw.trim();
                if (entry.length() > 255 || !entry.matches("[A-Za-z0-9.-]+(=[A-Za-z0-9.-]+)?")) {
                    throw new com.elaina.search.exception.BusinessException(
                            ErrorCode.PARAMS_ERROR, "图片代理格式应为 imageHost 或 imageHost=refererHost");
                }
                String[] parts = entry.split("=", 2);
                if (!allowedHosts.contains(parts[0])) {
                    throw new com.elaina.search.exception.BusinessException(
                            ErrorCode.PARAMS_ERROR, "图片主机必须写在 allowedHosts 中");
                }
                if (parts.length > 1 && !allowedHosts.contains(parts[1])) {
                    throw new com.elaina.search.exception.BusinessException(
                            ErrorCode.PARAMS_ERROR, "Referer 主机必须写在 allowedHosts 中");
                }
                if (!normalized.contains(entry) && normalized.size() < 20) {
                    normalized.add(entry);
                }
            }
        }
        Matcher matcher = META_PATTERN.matcher(source.getContent());
        ThrowUtils.throwIf(!matcher.find(), ErrorCode.PARAMS_ERROR, "脚本元数据格式非法");
        JsonNode node = JsonUtils.readTree(matcher.group(1));
        ThrowUtils.throwIf(!(node instanceof ObjectNode), ErrorCode.PARAMS_ERROR, "脚本元数据格式非法");
        ObjectNode metaNode = (ObjectNode) node;
        ArrayNode hostsNode = metaNode.putArray("imageProxyHosts");
        normalized.forEach(hostsNode::add);
        String content = source.getContent();
        source.setContent(content.substring(0, matcher.start(1))
                + JsonUtils.toJson(metaNode)
                + content.substring(matcher.end(1)));
        return scriptSourceMapper.updateById(source) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateImageProxyFlag(long id, long userId, boolean admin, boolean imageProxy) {
        ScriptSource source = requireEditable(id, userId, admin);
        String content = rewriteMetaJson(source, metaNode -> metaNode.put("imageProxy", imageProxy));
        source.setContent(content);
        return scriptSourceMapper.updateById(source) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateVisibility(long id, long userId, boolean admin, String visibility) {
        ScriptSource source = requireEditable(id, userId, admin);
        ScriptVisibilityEnum target = ScriptVisibilityEnum.getEnumByValue(visibility);
        ThrowUtils.throwIf(target == null, ErrorCode.PARAMS_ERROR, "可见性取值非法");
        ScriptSource update = new ScriptSource();
        update.setId(id);
        update.setVisibility(target.getValue());
        boolean updated = scriptSourceMapper.updateById(update) > 0;
        if (updated) {
            log.info("script source visibility changed, name={}, visibility={}, userId={}, admin={}",
                    source.getScriptName(), target.getValue(), userId, admin);
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateContent(long id, long userId, boolean admin, String content) {
        ScriptSource source = requireEditable(id, userId, admin);
        ThrowUtils.throwIf(StrUtil.isBlank(content), ErrorCode.PARAMS_ERROR, "脚本内容不能为空");
        ScriptMeta meta = ScriptMetaParser.parse(content);
        ThrowUtils.throwIf(meta == null || StrUtil.isBlank(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本缺少 nexus-script 元数据");
        ThrowUtils.throwIf(!source.getScriptName().equals(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本名不可修改（脚本名是注册表寻址键）");
        ThrowUtils.throwIf(SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null,
                ErrorCode.PARAMS_ERROR, "脚本 searchType 非法");
        StaticAnalysisResult analysis = staticAnalyzer.analyze(content);
        ThrowUtils.throwIf(!analysis.passed(), ErrorCode.PARAMS_ERROR,
                "静态扫描未通过：" + String.join("；", analysis.violations()));
        source.setContent(content);
        // 元数据可能被一并编辑：与 applyRevision 相同的字段同步逻辑
        source.setDisplayName(meta.getDisplayName());
        source.setDescription(meta.getDescription());
        source.setRequiresAuth(meta.isRequiresAuth());
        source.setAllowedHosts(meta.getAllowedHosts() == null ? null : JsonUtils.toJson(meta.getAllowedHosts()));
        source.setFilters(meta.getFilters() == null ? null : JsonUtils.toJson(meta.getFilters()));
        boolean updated = scriptSourceMapper.updateById(source) > 0;
        if (updated) {
            log.info("script source content updated, name={}, userId={}, admin={}",
                    source.getScriptName(), userId, admin);
        }
        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSource requireEditable(long id, long userId, boolean admin) {
        ScriptSource source = scriptSourceMapper.selectById(id);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        ThrowUtils.throwIf(!admin && !Objects.equals(source.getOwnerUserId(), userId),
                ErrorCode.NO_AUTH_ERROR, "只能修改自己的脚本源");
        return source;
    }

    /**
     * 重写脚本头部 nexus-script 元数据 JSON：定位注释块内 JSON 区间后按 editor 修改再拼回
     */
    private String rewriteMetaJson(ScriptSource source, Consumer<ObjectNode> editor) {
        Matcher matcher = META_PATTERN.matcher(source.getContent());
        ThrowUtils.throwIf(!matcher.find(), ErrorCode.PARAMS_ERROR, "脚本元数据格式非法");
        JsonNode node = JsonUtils.readTree(matcher.group(1));
        ThrowUtils.throwIf(!(node instanceof ObjectNode), ErrorCode.PARAMS_ERROR, "脚本元数据格式非法");
        ObjectNode metaNode = (ObjectNode) node;
        editor.accept(metaNode);
        String content = source.getContent();
        return content.substring(0, matcher.start(1))
                + JsonUtils.toJson(metaNode)
                + content.substring(matcher.end(1));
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
