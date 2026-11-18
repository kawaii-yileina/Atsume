package com.elaina.search.controller.script;

import java.util.List;
import java.util.Map;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本数据源管理接口（A2.5 自升级闭环的管理端入口）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class ScriptController {

    private final ScriptRegistry scriptRegistry;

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
     * 脚本健康记录（A3.4 审核台）：脚本元数据 + 失败计数 + 最近重载时间
     */
    @GetMapping("/health")
    public BaseResponse<Map<String, Object>> health() {
        List<Map<String, Object>> scripts = scriptRegistry.getDefinitions().stream()
                .map(def -> {
                    Map<String, Object> row = new java.util.LinkedHashMap<>();
                    row.put("name", def.meta().getName());
                    row.put("searchType", def.meta().getSearchType());
                    row.put("displayName", def.meta().getDisplayName());
                    row.put("requiresAuth", def.meta().isRequiresAuth());
                    row.put("location", def.location());
                    row.put("failureCount", scriptRegistry.failureCount(def.meta().getName()));
                    return row;
                })
                .toList();
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("lastReloadTime", scriptRegistry.getLastReloadTime());
        result.put("scripts", scripts);
        return ResultUtils.success(result);
    }
}
