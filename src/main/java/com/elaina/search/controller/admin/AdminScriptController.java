package com.elaina.search.controller.admin;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.PageRequest;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.dto.llm.LlmConfigUpdateRequest;
import com.elaina.search.model.vo.script.LlmConfigVO;
import com.elaina.search.model.vo.script.ScriptRevisionDetailVO;
import com.elaina.search.model.vo.script.ScriptRevisionVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.script.doctor.review.ReviewVerdict;
import com.elaina.search.service.llm.LlmConfigService;
import com.elaina.search.service.script.ScriptAdminService;
import com.elaina.search.service.script.ScriptSourceService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本机工坊维护接口：模型配置与脚本源运维。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminScriptController {

    private final ScriptAdminService scriptAdminService;

    private final ScriptSourceService scriptSourceService;

    private final LlmConfigService llmConfigService;

    private final LlmProviderRegistry llmProviderRegistry;

    @GetMapping("/script/revisions")
    public BaseResponse<IPage<ScriptRevisionVO>> listRevisions(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status) {
        return ResultUtils.success(scriptAdminService.pageRevisions(
                Math.max(current, 1), Math.min(Math.max(pageSize, 1), PageRequest.MAX_PAGE_SIZE),
                status));
    }

    @GetMapping("/script/revisions/{id}")
    public BaseResponse<ScriptRevisionDetailVO> revisionDetail(@PathVariable long id) {
        return ResultUtils.success(scriptAdminService.getRevisionDetail(id));
    }

    @PostMapping("/script/revisions/{id}/ai-review")
    public BaseResponse<ReviewVerdict> aiReview(@PathVariable long id) {
        return ResultUtils.success(scriptAdminService.aiReview(id));
    }

    @GetMapping("/script/sources")
    public BaseResponse<IPage<ScriptSourceVO>> listSources(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long pageSize,
            @RequestParam(required = false) String status) {
        IPage<ScriptSourceVO> page = scriptAdminService.pageSources(
                        Math.max(current, 1), Math.max(pageSize, 1), status)
                .convert(scriptSourceService::toVo);
        return ResultUtils.success(page);
    }

    @PostMapping("/script/sources/{id}/disable")
    public BaseResponse<Boolean> disableSource(@PathVariable long id) {
        return ResultUtils.success(scriptAdminService.disableSource(id));
    }

    @PostMapping("/script/sources/{id}/enable")
    public BaseResponse<Boolean> enableSource(@PathVariable long id) {
        return ResultUtils.success(scriptAdminService.enableSource(id));
    }

    @GetMapping("/llm/configs")
    public BaseResponse<List<LlmConfigVO>> llmConfigs() {
        return ResultUtils.success(llmConfigService.list());
    }

    @PutMapping("/llm/configs/{role}")
    public BaseResponse<Boolean> saveLlmConfig(@PathVariable String role,
                                               @RequestBody @Valid LlmConfigUpdateRequest body) {
        llmConfigService.save(requireRole(role), body);
        llmProviderRegistry.refresh();
        return ResultUtils.success(true);
    }

    @DeleteMapping("/llm/configs/{role}")
    public BaseResponse<Boolean> resetLlmConfig(@PathVariable String role) {
        llmConfigService.reset(requireRole(role));
        llmProviderRegistry.refresh();
        return ResultUtils.success(true);
    }

    @PostMapping("/llm/reload")
    public BaseResponse<Boolean> reloadLlm() {
        llmProviderRegistry.refresh();
        return ResultUtils.success(true);
    }

    private LlmRole requireRole(String role) {
        LlmRole parsed = LlmRole.fromValue(role);
        if (parsed == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "LLM 角色不合法");
        }
        return parsed;
    }
}
