package com.elaina.search.quality.health;

import java.time.LocalDateTime;

import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.script.health.ScriptStage;

/**
 * 单个脚本的健康快照：不可变，供接口和界面读取。
 *
 * @author elaina
 */
public record SourceHealthSnapshot(
        String scriptName,
        int searchFailureCount,
        int detailFailureCount,
        int playbackFailureCount,
        LocalDateTime lastSuccessTime,
        LocalDateTime lastSearchFailureTime,
        LocalDateTime lastFailureTime,
        ScriptStage lastFailureStage,
        ScriptFailureKind lastFailureKind,
        String lastFailureReason,
        LocalDateTime lastVerificationTime) {

    /**
     * 最近失败是否由人机验证触发：验证不是源故障，界面单独提示。
     */
    public boolean verificationPending() {
        return lastVerificationTime != null
                && (lastSuccessTime == null || lastVerificationTime.isAfter(lastSuccessTime))
                && (lastFailureTime == null || !lastFailureTime.isAfter(lastVerificationTime));
    }
}
