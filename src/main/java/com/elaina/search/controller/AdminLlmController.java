package com.elaina.search.controller;

import java.util.List;

import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.llm.LlmConfigUpdateRequest;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.model.vo.LlmConfigVO;
import com.elaina.search.service.LlmConfigService;

import cn.hutool.core.util.StrUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * LLM 角色配置管理接口（A4.1，admin）：按角色配置提供商/模型，运行时生效不重启
 *
 * @author elaina
 */
@RestController
@RequestMapping("/admin/llm")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class AdminLlmController {

    private final LlmConfigService llmConfigService;

    private final LlmProviderRegistry llmProviderRegistry;

    /**
     * 列出各角色配置（API Key 脱敏）
     */
    @GetMapping("/configs")
    public BaseResponse<List<LlmConfigVO>> list() {
        return ResultUtils.success(llmConfigService.list());
    }

    /**
     * 保存/覆盖角色配置（apiKey 留空保留原值）
     */
    @PutMapping("/configs/{role}")
    public BaseResponse<Boolean> save(@PathVariable String role,
                                      @RequestBody @Valid LlmConfigUpdateRequest request) {
        llmConfigService.save(parseRole(role), request);
        return ResultUtils.success(true);
    }

    /**
     * 删除角色 DB 覆盖，回退配置文件
     */
    @DeleteMapping("/configs/{role}")
    public BaseResponse<Boolean> reset(@PathVariable String role) {
        llmConfigService.reset(parseRole(role));
        return ResultUtils.success(true);
    }

    /**
     * 手动刷新提供者（一般无需调用，保存配置会自动刷新）
     */
    @PostMapping("/reload")
    public BaseResponse<Boolean> reload() {
        llmProviderRegistry.refresh();
        return ResultUtils.success(true);
    }

    private LlmRole parseRole(String role) {
        LlmRole parsed = StrUtil.isBlank(role) ? null
                : java.util.Arrays.stream(LlmRole.values())
                .filter(item -> item.getValue().equalsIgnoreCase(role.trim()))
                .findFirst().orElse(null);
        ThrowUtils.throwIf(parsed == null, ErrorCode.PARAMS_ERROR, "LLM 角色非法: " + role);
        return parsed;
    }
}
