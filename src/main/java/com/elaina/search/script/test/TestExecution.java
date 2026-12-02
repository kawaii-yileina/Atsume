package com.elaina.search.script.test;

import java.util.Map;

import com.elaina.search.script.engine.ScriptHttpEvidence;

/**
 * 一次沙箱试跑结果。
 *
 * @param success    是否成功执行（未抛异常）
 * @param result     脚本返回对象（失败时为空 Map）
 * @param error      失败原因（成功时为 null）
 * @param durationMs 耗时（毫秒）
 * @param evidence   本次执行的 HTTP 证据；未采集时为 null
 * @author elaina
 */
public record TestExecution(boolean success, Map<String, Object> result, String error,
                            long durationMs, ScriptHttpEvidence evidence) {

    /**
     * 不带 HTTP 证据的结果，用于测试和内部构造
     */
    public TestExecution(boolean success, Map<String, Object> result, String error, long durationMs) {
        this(success, result, error, durationMs, null);
    }

    public static TestExecution failed(String error) {
        return new TestExecution(false, Map.of(), error, 0L, null);
    }
}
