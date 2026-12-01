package com.elaina.search.script.doctor.probe;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;

import lombok.extern.slf4j.Slf4j;

/**
 * 源站整体不可用的终止判定。
 *
 * 只看本次探查的统计：一次都没抓成功、且失败全是 401/403/429/5xx 或网络异常时，
 * 站点本身不可用，继续生成或摘要都是白耗调用。
 *
 * 判定放在探查结束、摘要生成之前，避免站点已宕机还多花一次摘要请求。
 *
 * @author elaina
 */
@Slf4j
public final class SourceBlockCheck {

    private SourceBlockCheck() {
    }

    /**
     * 源站被判定为不可用时抛出业务异常，由调用方翻译成任务失败。
     */
    public static void throwIfBlocked(ProbeObservation observation, long taskId) {
        if (observation == null || !observation.sourceBlocked()) {
            return;
        }
        log.warn("script generation aborted, taskId={}, reason=source blocked, failures={}",
                taskId, observation.failureSummary());
        throw new BusinessException(ErrorCode.OPERATION_ERROR,
                "源站暂时不可用或拒绝访问（" + observation.failureSummary()
                        + "），已停止生成。请稍后重试，或换一个来源。");
    }
}
