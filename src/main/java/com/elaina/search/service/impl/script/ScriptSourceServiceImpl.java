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
import com.elaina.search.mapper.script.ScriptSourceHistoryMapper;
import com.elaina.search.mapper.script.ScriptSourceMapper;
import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptRevision;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.entity.script.ScriptSourceHistory;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.model.vo.script.ScriptSourceHistoryVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.quality.health.SourceHealthSnapshot;
import com.elaina.search.quality.health.SourceHealthTracker;
import com.elaina.search.script.analyze.ScriptStaticAnalyzer;
import com.elaina.search.script.analyze.StaticAnalysisResult;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.service.script.ScriptDevTaskService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.utils.text.JsonUtils;

import org.apache.commons.lang3.StringUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 生效脚本源实现：脚本全文与元数据都存在本地库，启用后直接进入注册表。
 * AI 修订或导入覆盖前会保存快照，误启用后可以回退。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptSourceServiceImpl implements ScriptSourceService {

    private static final Pattern META_PATTERN =
            Pattern.compile("/\\*\\s*atsume-script\\s*(\\{.*?})\\s*\\*/", Pattern.DOTALL);

    /**
     * 每个源保留的快照数量：够回退到近几次修改，又不会让本地库无限膨胀。
     */
    private static final int HISTORY_KEEP = 20;

    private final ScriptSourceMapper scriptSourceMapper;

    private final ScriptSourceHistoryMapper historyMapper;

    private final ScriptDevTaskService devTaskService;

    private final ScriptStaticAnalyzer staticAnalyzer;

    private final SourceHealthTracker healthTracker;

    @Override
    @Transactional(readOnly = true)
    public List<ScriptSource> listActive() {
        return scriptSourceMapper.selectList(new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getStatus, ScriptSourceStatusEnum.ACTIVE.getValue())
                .orderByDesc(ScriptSource::getCreateTime));
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSource getByName(String scriptName) {
        if (StringUtils.isBlank(scriptName)) {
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
    public IPage<ScriptSource> page(long current, long pageSize, String status) {
        LambdaQueryWrapper<ScriptSource> wrapper = new LambdaQueryWrapper<ScriptSource>()
                .orderByDesc(ScriptSource::getCreateTime);
        if (StringUtils.isNotBlank(status)) {
            wrapper.eq(ScriptSource::getStatus, status);
        }
        return scriptSourceMapper.selectPage(
                new Page<>(Math.max(current, 1), Math.min(pageSize, 50)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptSource applyRevision(ScriptRevision revision) {
        ThrowUtils.throwIf(revision == null || StringUtils.isBlank(revision.getScriptName()),
                ErrorCode.PARAMS_ERROR, "修订版本不合法");
        ScriptMeta meta = ScriptMetaParser.parse(revision.getContent());
        ThrowUtils.throwIf(meta == null || StringUtils.isBlank(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本缺少 atsume-script 元数据");
        ThrowUtils.throwIf(SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null,
                ErrorCode.PARAMS_ERROR, "脚本 searchType 非法");

        ScriptSource existing = getByName(revision.getScriptName());
        boolean creating = existing == null;
        if (!creating) {
            // 启用 AI 修订会替换当前源码，先给旧内容留一份快照，误启用后可回退。
            snapshotBeforeChange(existing, revision.getContent(), "AI 启用前");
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
        if (StringUtils.isBlank(source.getSourceUrl()) && revision.getTaskId() != null) {
            ScriptDevTask task = devTaskService.getById(revision.getTaskId());
            if (task != null && StringUtils.isNotBlank(task.getTargetUrl())) {
                source.setSourceUrl(task.getTargetUrl());
            }
        }
        // 桌面版所有脚本源都在本机直接可用。
        if (creating) {
            source.setFailureCount(0);
            scriptSourceMapper.insert(source);
        } else {
            scriptSourceMapper.updateById(source);
        }
        log.info("script source applied, name={}, revisionId={}, creating={}",
                source.getScriptName(), revision.getId(), creating);
        // 脚本内容变了，旧的失败次数不再代表当前版本
        healthTracker.reset(source.getScriptName());
        return source;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScriptSource importScript(String content, boolean overwrite) {
        ScriptMeta meta = validateImportedContent(content);
        ScriptSource existing = getByName(meta.getName());
        ThrowUtils.throwIf(existing != null && !overwrite,
                ErrorCode.PARAMS_ERROR, "同名脚本已存在：" + meta.getName());

        boolean creating = existing == null;
        if (!creating) {
            // 覆盖前先留快照，用户误导入后可以回到原来的内容。
            snapshotBeforeChange(existing, content, "导入覆盖前");
        }
        ScriptSource source = creating ? new ScriptSource() : existing;
        source.setScriptName(meta.getName());
        source.setSearchType(meta.getSearchType());
        source.setStatus(ScriptSourceStatusEnum.ACTIVE.getValue());
        // 导入内容不是由修订流水线产生的，清掉旧修订指针，避免历史修订和当前内容对不上。
        source.setActiveRevisionId(null);
        source.setFailureCount(0);
        source.setLastReloadTime(LocalDateTime.now());
        applyContent(source, content, meta);
        if (creating) {
            scriptSourceMapper.insert(source);
        } else {
            scriptSourceMapper.updateById(source);
        }
        healthTracker.reset(source.getScriptName());
        log.info("script source imported, name={}, creating={}", source.getScriptName(), creating);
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
    public boolean updateStatus(long id, ScriptSourceStatusEnum status) {
        ScriptSource source = requireEditable(id);
        ThrowUtils.throwIf(status == null, ErrorCode.PARAMS_ERROR, "脚本源状态非法");
        ScriptSource update = new ScriptSource();
        update.setId(id);
        update.setStatus(status.getValue());
        boolean updated = scriptSourceMapper.updateById(update) > 0;
        if (updated) {
            log.info("script source status changed, name={}, status={}",
                    source.getScriptName(), status.getValue());
        }
        return updated;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean delete(long id) {
        ScriptSource source = requireEditable(id);
        boolean deleted = scriptSourceMapper.deleteById(id) > 0;
        if (deleted) {
            healthTracker.reset(source.getScriptName());
            log.info("script source deleted, name={}, id={}", source.getScriptName(), id);
        }
        return deleted;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void markReloaded(String scriptName) {
        if (StringUtils.isBlank(scriptName)) {
            return;
        }
        ScriptSource update = new ScriptSource();
        update.setFailureCount(0);
        update.setLastReloadTime(LocalDateTime.now());
        scriptSourceMapper.update(update, new LambdaQueryWrapper<ScriptSource>()
                .eq(ScriptSource::getScriptName, scriptName));
        // 重新加载视为一次干净起点，旧失败计数不再沿用
        healthTracker.reset(scriptName);
    }

    @Override
    public ScriptSourceVO toVo(ScriptSource source) {
        if (source == null) {
            return null;
        }
        ScriptMeta meta = ScriptMetaParser.parse(source.getContent());
        SourceHealthSnapshot health = healthTracker.snapshot(source.getScriptName()).orElse(null);
        return ScriptSourceVO.builder()
                .id(source.getId())
                .scriptName(source.getScriptName())
                .searchType(source.getSearchType())
                .displayName(source.getDisplayName())
                .description(source.getDescription())
                .sourceUrl(source.getSourceUrl())
                .status(source.getStatus())
                .requiresAuth(source.getRequiresAuth())
                .imageProxy(meta == null ? null : meta.getImageProxy())
                .imageProxyHosts(meta == null ? null : meta.getImageProxyHosts())
                .failureCount(health == null ? 0 : health.searchFailureCount())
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
    public boolean updateImageProxyHosts(long id, List<String> imageProxyHosts) {
        ScriptSource source = scriptSourceMapper.selectById(id);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        ScriptMeta meta = ScriptMetaParser.parse(source.getContent());
        ThrowUtils.throwIf(meta == null, ErrorCode.PARAMS_ERROR, "脚本缺少 atsume-script 元数据");
        List<String> allowedHosts = meta.getAllowedHosts() == null ? List.of() : meta.getAllowedHosts();
        List<String> normalized = new ArrayList<>();
        if (imageProxyHosts != null) {
            for (String raw : imageProxyHosts) {
                if (StringUtils.isBlank(raw)) {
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
    public boolean updateImageProxyFlag(long id, boolean imageProxy) {
        ScriptSource source = requireEditable(id);
        String content = rewriteMetaJson(source, metaNode -> metaNode.put("imageProxy", imageProxy));
        source.setContent(content);
        return scriptSourceMapper.updateById(source) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateContent(long id, String content) {
        ScriptSource source = requireEditable(id);
        ScriptMeta meta = validateContent(source, content);
        snapshotBeforeChange(source, content, "手动编辑前");
        applyContent(source, content, meta);
        boolean updated = scriptSourceMapper.updateById(source) > 0;
        if (updated) {
            healthTracker.reset(source.getScriptName());
            log.info("script source content updated, name={}", source.getScriptName());
        }
        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptSourceHistoryVO> listHistory(long id, int limit) {
        ScriptSource source = requireEditable(id);
        int safeLimit = Math.min(Math.max(limit, 1), HISTORY_KEEP);
        List<ScriptSourceHistory> rows = historyMapper.selectList(
                new LambdaQueryWrapper<ScriptSourceHistory>()
                        .eq(ScriptSourceHistory::getSourceId, source.getId())
                        .orderByDesc(ScriptSourceHistory::getId)
                        .last("LIMIT " + safeLimit));
        return rows.stream()
                .map(row -> toHistoryVo(row, false))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSourceHistoryVO getHistory(long id, long historyId) {
        ScriptSource source = requireEditable(id);
        ScriptSourceHistory history = historyMapper.selectById(historyId);
        ThrowUtils.throwIf(history == null || !Objects.equals(history.getSourceId(), source.getId()),
                ErrorCode.NOT_FOUND_ERROR, "历史版本不存在");
        return toHistoryVo(history, true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean rollback(long id, long historyId) {
        ScriptSource source = requireEditable(id);
        ScriptSourceHistory history = historyMapper.selectById(historyId);
        ThrowUtils.throwIf(history == null || !Objects.equals(history.getSourceId(), source.getId()),
                ErrorCode.NOT_FOUND_ERROR, "历史版本不存在");
        // 回滚内容同样要过当前校验规则：静态扫描规则升级后，历史内容不一定仍然合格。
        ScriptMeta meta = validateContent(source, history.getContent());
        snapshotBeforeChange(source, history.getContent(), "回退前");
        applyContent(source, history.getContent(), meta);
        boolean updated = scriptSourceMapper.updateById(source) > 0;
        if (updated) {
            healthTracker.reset(source.getScriptName());
            log.info("script source rolled back, name={}, historyId={}",
                    source.getScriptName(), historyId);
        }
        return updated;
    }

    /**
     * 校验导入内容：导入没有既有源可对照，因此只校验元数据、类型和静态规则。
     */
    private ScriptMeta validateImportedContent(String content) {
        ThrowUtils.throwIf(StringUtils.isBlank(content), ErrorCode.PARAMS_ERROR, "脚本内容不能为空");
        ScriptMeta meta = ScriptMetaParser.parse(content);
        ThrowUtils.throwIf(meta == null || StringUtils.isBlank(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本缺少 atsume-script 元数据");
        ThrowUtils.throwIf(SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null,
                ErrorCode.PARAMS_ERROR, "脚本 searchType 非法");
        StaticAnalysisResult analysis = staticAnalyzer.analyze(content);
        ThrowUtils.throwIf(!analysis.passed(), ErrorCode.PARAMS_ERROR,
                "静态扫描未通过：" + String.join("；", analysis.violations()));
        return meta;
    }

    /**
     * 校验用户提交/回退的脚本内容：元数据、脚本名、类型和静态扫描都通过才允许落库。
     * 校验放在写入之前，避免坏脚本进入注册表后整个源消失。
     */
    private ScriptMeta validateContent(ScriptSource source, String content) {
        ThrowUtils.throwIf(StringUtils.isBlank(content), ErrorCode.PARAMS_ERROR, "脚本内容不能为空");
        ScriptMeta meta = ScriptMetaParser.parse(content);
        ThrowUtils.throwIf(meta == null || StringUtils.isBlank(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本缺少 atsume-script 元数据");
        ThrowUtils.throwIf(!source.getScriptName().equals(meta.getName()),
                ErrorCode.PARAMS_ERROR, "脚本名不可修改（脚本名是注册表寻址键）");
        ThrowUtils.throwIf(SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null,
                ErrorCode.PARAMS_ERROR, "脚本 searchType 非法");
        StaticAnalysisResult analysis = staticAnalyzer.analyze(content);
        ThrowUtils.throwIf(!analysis.passed(), ErrorCode.PARAMS_ERROR,
                "静态扫描未通过：" + String.join("；", analysis.violations()));
        return meta;
    }

    /**
     * 把已校验的内容和元数据字段写进实体（不落库）。
     */
    private void applyContent(ScriptSource source, String content, ScriptMeta meta) {
        source.setContent(content);
        source.setDisplayName(meta.getDisplayName());
        source.setDescription(meta.getDescription());
        source.setRequiresAuth(meta.isRequiresAuth());
        source.setAllowedHosts(meta.getAllowedHosts() == null ? null : JsonUtils.toJson(meta.getAllowedHosts()));
        source.setFilters(meta.getFilters() == null ? null : JsonUtils.toJson(meta.getFilters()));
    }

    /**
     * 内容真正变化前留一份快照；内容相同（例如重复保存）不产生无意义历史。
     */
    private void snapshotBeforeChange(ScriptSource source, String nextContent, String note) {
        if (source == null || source.getId() == null || StringUtils.isBlank(source.getContent())) {
            return;
        }
        if (Objects.equals(source.getContent(), nextContent)) {
            return;
        }
        ScriptSourceHistory history = new ScriptSourceHistory();
        history.setSourceId(source.getId());
        history.setScriptName(source.getScriptName());
        history.setContent(source.getContent());
        history.setNote(note);
        historyMapper.insert(history);
        historyMapper.prune(source.getId(), HISTORY_KEEP);
    }

    private ScriptSourceHistoryVO toHistoryVo(ScriptSourceHistory history, boolean withContent) {
        return ScriptSourceHistoryVO.builder()
                .id(history.getId())
                .sourceId(history.getSourceId())
                .scriptName(history.getScriptName())
                .note(history.getNote())
                .createTime(history.getCreateTime())
                .content(withContent ? history.getContent() : null)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public ScriptSource requireEditable(long id) {
        ScriptSource source = scriptSourceMapper.selectById(id);
        ThrowUtils.throwIf(source == null, ErrorCode.NOT_FOUND_ERROR, "脚本源不存在");
        return source;
    }

    /**
     * 重写脚本头部 atsume-script 元数据 JSON：定位注释块内 JSON 区间后按 editor 修改再拼回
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

}
