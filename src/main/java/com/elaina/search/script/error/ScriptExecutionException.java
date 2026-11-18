package com.elaina.search.script.error;

/**
 * 脚本执行异常：语法错误、超时中断、资源超限、脚本内 throw 等统一包装，
 * 上层（注册器失败计数 / AI 诊断）据此分类处理
 *
 * @author elaina
 */
public class ScriptExecutionException extends RuntimeException {

    public ScriptExecutionException(String message) {
        super(message);
    }

    public ScriptExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
