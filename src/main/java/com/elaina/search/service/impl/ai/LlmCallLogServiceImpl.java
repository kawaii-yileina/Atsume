package com.elaina.search.service.impl.ai;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.ai.LlmCallLogMapper;
import com.elaina.search.model.dto.ai.LlmCallLogQuery;
import com.elaina.search.model.entity.ai.LlmCallLog;
import com.elaina.search.model.vo.ai.LlmCallLogDetailVO;
import com.elaina.search.model.vo.ai.LlmCallLogVO;
import com.elaina.search.service.ai.LlmCallLogService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 模型调用审计实现。
 *
 * 列表查询只选定位与成本字段，正文留在详情查询；这样按任务翻页时不会把几十万字符的
 * 请求快照一起读进内存。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class LlmCallLogServiceImpl implements LlmCallLogService {

    private final LlmCallLogMapper llmCallLogMapper;

    @Override
    public void save(LlmCallLog log) {
        llmCallLogMapper.insert(log);
    }

    @Override
    @Transactional(readOnly = true)
    public IPage<LlmCallLogVO> page(LlmCallLogQuery query) {
        LlmCallLogQuery condition = query == null
                ? new LlmCallLogQuery(null, null, null, null, null, null, null, 1, 20) : query;
        Page<LlmCallLog> page = new Page<>(condition.current(), condition.pageSize());
        LambdaQueryWrapper<LlmCallLog> wrapper = new LambdaQueryWrapper<>();
        // 列表不读取正文大字段：请求快照可能几十万字符，翻页时没必要把它们从磁盘读进内存
        wrapper.select(LlmCallLog::getId, LlmCallLog::getScopeType, LlmCallLog::getTaskId,
                LlmCallLog::getRevisionId, LlmCallLog::getRoundNo, LlmCallLog::getStepId,
                LlmCallLog::getSessionKey, LlmCallLog::getRole, LlmCallLog::getModel,
                LlmCallLog::getStatus, LlmCallLog::getFinishReason, LlmCallLog::getErrorType,
                LlmCallLog::getErrorMessage, LlmCallLog::getTokensInput, LlmCallLog::getTokensOutput,
                LlmCallLog::getTokensTotal, LlmCallLog::getTokensCacheRead,
                LlmCallLog::getTokensCacheWrite, LlmCallLog::getDurationMs,
                LlmCallLog::getRequestChars, LlmCallLog::getResponseChars,
                LlmCallLog::getRequestTime, LlmCallLog::getCompleteTime);
        if (condition.taskId() != null) {
            wrapper.eq(LlmCallLog::getTaskId, condition.taskId());
        }
        if (condition.revisionId() != null) {
            wrapper.eq(LlmCallLog::getRevisionId, condition.revisionId());
        }
        if (StringUtils.isNotBlank(condition.sessionKey())) {
            wrapper.eq(LlmCallLog::getSessionKey, condition.sessionKey());
        }
        if (StringUtils.isNotBlank(condition.role())) {
            wrapper.eq(LlmCallLog::getRole, condition.role());
        }
        if (StringUtils.isNotBlank(condition.status())) {
            wrapper.eq(LlmCallLog::getStatus, condition.status());
        }
        if (condition.from() != null) {
            wrapper.ge(LlmCallLog::getRequestTime, condition.from());
        }
        if (condition.to() != null) {
            wrapper.le(LlmCallLog::getRequestTime, condition.to());
        }
        wrapper.orderByDesc(LlmCallLog::getRequestTime).orderByDesc(LlmCallLog::getId);
        return llmCallLogMapper.selectPage(page, wrapper).convert(this::toVo);
    }

    @Override
    @Transactional(readOnly = true)
    public LlmCallLogDetailVO detail(long id) {
        LlmCallLog log = llmCallLogMapper.selectById(id);
        ThrowUtils.throwIf(log == null, ErrorCode.NOT_FOUND_ERROR, "模型调用记录不存在");
        return toDetailVo(log);
    }

    @Override
    public int deleteBefore(LocalDateTime cutoff) {
        if (cutoff == null) {
            return 0;
        }
        return llmCallLogMapper.delete(new LambdaQueryWrapper<LlmCallLog>()
                .lt(LlmCallLog::getRequestTime, cutoff));
    }

    private LlmCallLogVO toVo(LlmCallLog log) {
        return LlmCallLogVO.builder()
                .id(log.getId())
                .scopeType(log.getScopeType())
                .taskId(log.getTaskId())
                .revisionId(log.getRevisionId())
                .roundNo(log.getRoundNo())
                .stepId(log.getStepId())
                .sessionKey(log.getSessionKey())
                .role(log.getRole())
                .model(log.getModel())
                .status(log.getStatus())
                .finishReason(log.getFinishReason())
                .errorType(log.getErrorType())
                .errorMessage(log.getErrorMessage())
                .tokensInput(log.getTokensInput())
                .tokensOutput(log.getTokensOutput())
                .tokensTotal(log.getTokensTotal())
                .tokensCacheRead(log.getTokensCacheRead())
                .tokensCacheWrite(log.getTokensCacheWrite())
                .durationMs(log.getDurationMs())
                .requestChars(log.getRequestChars())
                .responseChars(log.getResponseChars())
                .requestTime(log.getRequestTime())
                .completeTime(log.getCompleteTime())
                .build();
    }

    private LlmCallLogDetailVO toDetailVo(LlmCallLog log) {
        return LlmCallLogDetailVO.builder()
                .id(log.getId())
                .scopeType(log.getScopeType())
                .taskId(log.getTaskId())
                .revisionId(log.getRevisionId())
                .roundNo(log.getRoundNo())
                .stepId(log.getStepId())
                .sessionKey(log.getSessionKey())
                .role(log.getRole())
                .model(log.getModel())
                .status(log.getStatus())
                .finishReason(log.getFinishReason())
                .errorType(log.getErrorType())
                .errorMessage(log.getErrorMessage())
                .tokensInput(log.getTokensInput())
                .tokensOutput(log.getTokensOutput())
                .tokensTotal(log.getTokensTotal())
                .tokensCacheRead(log.getTokensCacheRead())
                .tokensCacheWrite(log.getTokensCacheWrite())
                .durationMs(log.getDurationMs())
                .requestChars(log.getRequestChars())
                .responseChars(log.getResponseChars())
                .requestTime(log.getRequestTime())
                .completeTime(log.getCompleteTime())
                .requestJson(log.getRequestJson())
                .responseText(log.getResponseText())
                .responseThinking(log.getResponseThinking())
                .toolCallsJson(log.getToolCallsJson())
                .build();
    }
}
