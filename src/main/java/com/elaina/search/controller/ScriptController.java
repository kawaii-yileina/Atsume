package com.elaina.search.controller;

import java.util.List;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.script.ScriptDefinition;
import com.elaina.search.script.ScriptRegistry;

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
}
