package com.elaina.search.service.impl.script;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.elaina.search.mapper.script.ScriptRevisionStepMapper;
import com.elaina.search.model.entity.script.ScriptRevisionStep;
import com.elaina.search.model.enums.ScriptRevisionStepStatusEnum;
import com.elaina.search.service.script.ScriptRevisionStepService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 脚本修订步骤结果实现。
 *
 * 这里刻意不做“每次执行插一行”：一个修订内每个步骤只保留最新结果，
 * 查询和展示都简单；需要追溯每一步执行细节时读取 script_revision_event。
 *
 * @author elaina
 */
@Service
@RequiredArgsConstructor
public class ScriptRevisionStepServiceImpl implements ScriptRevisionStepService {

    private final ScriptRevisionStepMapper scriptRevisionStepMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void begin(long revisionId, int roundNo, String stepId, String stepName) {
        ScriptRevisionStep existing = findByRevisionAndStep(revisionId, stepId);
        if (existing == null) {
            ScriptRevisionStep step = new ScriptRevisionStep();
            step.setRevisionId(revisionId);
            step.setStepId(stepId);
            step.setStepName(stepName);
            step.setStatus(ScriptRevisionStepStatusEnum.RUNNING.getValue());
            step.setAttemptNo(1);
            step.setRoundNo(roundNo);
            scriptRevisionStepMapper.insert(step);
            return;
        }
        int attempt = existing.getAttemptNo() == null ? 1 : existing.getAttemptNo() + 1;
        // 重新进入 RUNNING 时必须清掉上一轮的结论，否则界面会显示“执行中 + 上次摘要”
        scriptRevisionStepMapper.update(null, new UpdateWrapper<ScriptRevisionStep>()
                .eq("id", existing.getId())
                .set("step_name", stepName)
                .set("status", ScriptRevisionStepStatusEnum.RUNNING.getValue())
                .set("summary", null)
                .set("detail_json", null)
                .set("duration_ms", null)
                .set("attempt_no", attempt)
                .set("round_no", roundNo)
                .set("update_time", java.time.LocalDateTime.now()));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void finish(long revisionId, int roundNo, String stepId, String stepName,
                       String status, String summary, String detailJson, long durationMs) {
        ScriptRevisionStep existing = findByRevisionAndStep(revisionId, stepId);
        if (existing == null) {
            ScriptRevisionStep step = new ScriptRevisionStep();
            step.setRevisionId(revisionId);
            step.setStepId(stepId);
            step.setStepName(stepName);
            step.setStatus(status);
            step.setSummary(StringUtils.abbreviate(StringUtils.defaultString(summary), 500));
            step.setDetailJson(detailJson);
            step.setDurationMs(durationMs);
            step.setAttemptNo(1);
            step.setRoundNo(roundNo);
            scriptRevisionStepMapper.insert(step);
            return;
        }
        scriptRevisionStepMapper.update(null, new UpdateWrapper<ScriptRevisionStep>()
                .eq("id", existing.getId())
                .set("step_name", stepName)
                .set("status", status)
                .set("summary", StringUtils.abbreviate(StringUtils.defaultString(summary), 500))
                .set("detail_json", detailJson)
                .set("duration_ms", durationMs)
                .set("round_no", roundNo)
                .set("update_time", java.time.LocalDateTime.now()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScriptRevisionStep> listByRevision(long revisionId) {
        return scriptRevisionStepMapper.selectList(new LambdaQueryWrapper<ScriptRevisionStep>()
                .eq(ScriptRevisionStep::getRevisionId, revisionId)
                .orderByAsc(ScriptRevisionStep::getId));
    }

    private ScriptRevisionStep findByRevisionAndStep(long revisionId, String stepId) {
        return scriptRevisionStepMapper.selectOne(new LambdaQueryWrapper<ScriptRevisionStep>()
                .eq(ScriptRevisionStep::getRevisionId, revisionId)
                .eq(ScriptRevisionStep::getStepId, stepId)
                .last("limit 1"));
    }
}
