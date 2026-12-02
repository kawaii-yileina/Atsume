package com.elaina.search.script.doctor;

import com.elaina.search.model.entity.script.ScriptDevTask;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptDevKindEnum;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.model.ScriptTargetMatcher;
import com.elaina.search.service.script.ScriptSourceService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 修复任务的底稿定位。
 *
 * 原脚本可能来自数据库，也可能是内置源，两者都要能被修复；
 * 只按数据库查会把内置源当成新建源，产出另一份同名脚本。
 *
 * @author elaina
 */
@Component
@RequiredArgsConstructor
public class FixTargetResolver {

    private final ScriptSourceService sourceService;

    private final ScriptRegistry scriptRegistry;

    /**
     * @return 修复底稿；不是修复任务或找不到原脚本时返回 null
     */
    public FixTarget resolve(ScriptDevTask task) {
        if (!ScriptDevKindEnum.FIX.getValue().equals(task.getKind())) {
            return null;
        }
        if (StringUtils.isNotBlank(task.getSourceScriptName())) {
            ScriptSource byName = sourceService.getByName(task.getSourceScriptName());
            if (byName != null) {
                return new FixTarget(byName.getScriptName(), byName.getContent());
            }
            var definition = scriptRegistry.getDefinition(task.getSourceScriptName());
            if (definition != null) {
                return new FixTarget(definition.meta().getName(), definition.content());
            }
        }
        if (StringUtils.isBlank(task.getTargetUrl())) {
            return null;
        }
        ScriptSource byUrl = sourceService.listActive().stream()
                .filter(source -> task.getTargetUrl().equals(source.getSourceUrl()))
                .findFirst()
                .orElse(null);
        if (byUrl != null) {
            return new FixTarget(byUrl.getScriptName(), byUrl.getContent());
        }
        // 内置源没有 sourceUrl，用 allowedHosts 和目标主机做保守匹配
        String matchedName = ScriptTargetMatcher.findScriptName(
                scriptRegistry.getDefinitions(), task.getTargetUrl());
        if (StringUtils.isNotBlank(matchedName)) {
            var definition = scriptRegistry.getDefinition(matchedName);
            if (definition != null) {
                return new FixTarget(definition.meta().getName(), definition.content());
            }
        }
        return null;
    }

    /**
     * 修复底稿：脚本名 + 当前内容
     */
    public record FixTarget(String scriptName, String content) {
    }
}
