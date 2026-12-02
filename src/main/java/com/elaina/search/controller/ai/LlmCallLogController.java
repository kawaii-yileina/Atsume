package com.elaina.search.controller.ai;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.dto.ai.LlmCallLogQuery;
import com.elaina.search.model.enums.LlmCallStatusEnum;
import com.elaina.search.model.vo.ai.LlmCallLogDetailVO;
import com.elaina.search.model.vo.ai.LlmCallLogVO;
import com.elaina.search.service.ai.LlmCallLogService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 模型调用审计接口：按任务、修订、会话、角色和时间查询调用记录。
 *
 * 列表接口不返回正文，详情接口返回完整请求与响应；前端展示方案确定前，
 * 这组接口先供本地排查和成本核对使用。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/ai/llm-calls")
@RequiredArgsConstructor
public class LlmCallLogController {

    private final LlmCallLogService llmCallLogService;

    @GetMapping
    public BaseResponse<IPage<LlmCallLogVO>> list(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Long revisionId,
            @RequestParam(required = false) String sessionKey,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long pageSize) {
        String normalizedStatus = null;
        if (StringUtils.isNotBlank(status)) {
            LlmCallStatusEnum statusEnum = LlmCallStatusEnum.fromValue(status);
            ThrowUtils.throwIf(statusEnum == null, ErrorCode.PARAMS_ERROR,
                    "status 只支持 SUCCESS 或 ERROR");
            normalizedStatus = statusEnum.getValue();
        }
        return ResultUtils.success(llmCallLogService.page(
                new LlmCallLogQuery(taskId, revisionId, sessionKey, role, normalizedStatus,
                        from, to, current, pageSize)));
    }

    @GetMapping("/{id}")
    public BaseResponse<LlmCallLogDetailVO> detail(@PathVariable long id) {
        return ResultUtils.success(llmCallLogService.detail(id));
    }
}
