package com.elaina.search.controller.script;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.quality.health.SourceHealthService;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本数据源接口（A2.5 自升级闭环的本机入口）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script")
@RequiredArgsConstructor
public class ScriptController {

    private final ScriptRegistry scriptRegistry;

    private final SourceHealthService sourceHealthService;

    /**
     * 脚本热重载：重新装载内置 + 外部目录脚本（站点改版修复脚本后无需重启应用）
     */
    @PostMapping("/reload")
    public BaseResponse<List<String>> reload() {
        scriptRegistry.reload();
        return ResultUtils.success(scriptRegistry.getDefinitions()
                .stream().map(def -> def.meta().getName()).toList());
    }

    /**
     * 已装载脚本清单（名称 + 来源位置）
     */
    @GetMapping("/list")
    public BaseResponse<List<String>> list() {
        return ResultUtils.success(scriptRegistry.getDefinitions()
                .stream().map(ScriptDefinition::location).toList());
    }

    /**
     * 已装载脚本清单（内置 + 数据库），含存储来源与“是否覆盖了内置版本”。
     * 工坊用它展示全部可用源，而不是只看数据库里自己建的源。
     */
    @GetMapping("/health")
    public BaseResponse<Map<String, Object>> health() {
        List<Map<String, Object>> scripts = scriptRegistry.getRegisteredScripts().stream()
                .map(script -> {
                    var def = script.definition();
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", def.meta().getName());
                    row.put("searchType", def.meta().getSearchType());
                    row.put("displayName", def.meta().getDisplayName());
                    row.put("description", def.meta().getDescription());
                    row.put("requiresAuth", def.meta().isRequiresAuth());
                    row.put("allowedHosts", def.meta().getAllowedHosts());
                    row.put("location", def.location());
                    row.put("origin", script.origin());
                    row.put("shadowedBuiltin", scriptRegistry.isBuiltinShadowed(def.meta().getName()));
                    row.put("failureCount", scriptRegistry.failureCount(def.meta().getName()));
                    SourceHealthService.SourceHealthView health =
                            sourceHealthService.healthOf(def.meta().getName());
                    row.put("healthStatus", health.status());
                    row.put("searchFailureCount", health.searchFailureCount());
                    row.put("detailFailureCount", health.detailFailureCount());
                    row.put("playbackFailureCount", health.playbackFailureCount());
                    row.put("lastSuccessTime", health.lastSuccessTime());
                    row.put("lastFailureTime", health.lastFailureTime());
                    row.put("lastFailureStage", health.lastFailureStage());
                    row.put("lastFailureKind", health.lastFailureKind());
                    row.put("lastFailureReason", health.lastFailureReason());
                    row.put("lastVerificationTime", health.lastVerificationTime());
                    row.put("verificationPending", health.verificationPending());
                    return row;
                })
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("lastReloadTime", scriptRegistry.getLastReloadTime());
        result.put("scripts", scripts);
        return ResultUtils.success(result);
    }

    /**
     * 单个脚本的健康详情：工坊浮层读取三阶段失败次数、最近成功与最近失败原因。
     */
    @GetMapping("/health/{name}")
    public BaseResponse<SourceHealthService.SourceHealthView> healthDetail(@PathVariable String name) {
        if (scriptRegistry.getRegistered(name) == null) {
            throw new BusinessException(
                    ErrorCode.NOT_FOUND_ERROR, "脚本不存在或未装载");
        }
        return ResultUtils.success(sourceHealthService.healthOf(name));
    }

    /**
     * 重置健康状态：脚本修好但仍在冷却期时，用户手动恢复，不必等冷却结束。
     */
    @PostMapping("/health/{name}/reset")
    public BaseResponse<SourceHealthService.SourceHealthView> resetHealth(@PathVariable String name) {
        if (scriptRegistry.getRegistered(name) == null) {
            throw new com.elaina.search.exception.BusinessException(
                    com.elaina.search.common.ErrorCode.NOT_FOUND_ERROR, "脚本不存在或未装载");
        }
        sourceHealthService.reset(name);
        return ResultUtils.success(sourceHealthService.healthOf(name));
    }

    /**
     * 读取当前生效脚本全文（内置源也可读）。
     * 内置源没有数据库记录，只读；数据库源通过 /script/sources/{id}/content 编辑。
     */
    @GetMapping("/content")
    public BaseResponse<Map<String, Object>> content(@RequestParam String name) {
        var registered = scriptRegistry.getRegistered(name);
        if (registered == null) {
            throw new com.elaina.search.exception.BusinessException(
                    com.elaina.search.common.ErrorCode.NOT_FOUND_ERROR, "脚本不存在或未装载");
        }
        var def = registered.definition();
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("name", def.meta().getName());
        result.put("displayName", def.meta().getDisplayName());
        result.put("searchType", def.meta().getSearchType());
        result.put("description", def.meta().getDescription());
        result.put("requiresAuth", def.meta().isRequiresAuth());
        result.put("location", def.location());
        result.put("origin", registered.origin());
        result.put("shadowedBuiltin", scriptRegistry.isBuiltinShadowed(def.meta().getName()));
        result.put("content", def.content());
        return ResultUtils.success(result);
    }
}
