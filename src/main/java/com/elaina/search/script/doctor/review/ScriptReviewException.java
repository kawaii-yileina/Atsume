package com.elaina.search.script.doctor.review;

import com.elaina.search.script.doctor.pipeline.FailureCause;

/**
 * 审核过程失败，携带归因。
 *
 * 调用模型失败归模型服务不可用；模型输出无法解析归输出不合法。
 * 两者都不代表脚本不安全，调用方不应据此判定脚本有问题。
 *
 * @author elaina
 */
public class ScriptReviewException extends RuntimeException {

    private final FailureCause cause;

    public ScriptReviewException(FailureCause cause, String message) {
        super(message);
        this.cause = cause;
    }

    public ScriptReviewException(FailureCause cause, String message, Throwable original) {
        super(message, original);
        this.cause = cause;
    }

    public FailureCause getCauseType() {
        return cause;
    }
}
