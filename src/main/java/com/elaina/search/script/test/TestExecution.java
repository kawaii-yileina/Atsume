package com.elaina.search.script.test;

import java.util.Map;

/**
 * 一次沙箱试跑结果（A4.1 §9.5 TEST 阶段）
 *
 * @param success    是否成功执行（未抛异常）
 * @param result     脚本返回对象（失败时为空 Map）
 * @param error      失败原因（成功时为 null）
 * @param durationMs 耗时（毫秒）
 * @author elaina
 */
public record TestExecution(boolean success, Map<String, Object> result, String error, long durationMs) {

    public static TestExecution failed(String error) {
        return new TestExecution(false, Map.of(), error, 0L);
    }
}
