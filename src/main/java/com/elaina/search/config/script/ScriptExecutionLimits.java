package com.elaina.search.config.script;

/**
 * 脚本执行期的固定限制。
 *
 * 生产环境使用 {@link #DEFAULT}；测试需要缩短超时或放大响应体时构造独立实例，
 * 不改动全局状态，也不通过配置文件控制。
 *
 * @param statementLimit 单次执行的语句数上限
 * @param timeoutMillis 单次执行超时（毫秒）
 * @param httpTimeoutMillis 脚本 HTTP 连接/读取超时（毫秒）
 * @param maxBodySize 单次 HTTP 响应体上限（字节）
 * @param egressMaxRequestsPerExecution 单次执行的出网请求上限
 * @param egressMaxPerHostPerSecond 每主机每秒请求上限
 * @param imageProxyMaxBytes 图片代理单次响应体上限（字节）
 * @param mediaPlaylistMaxBytes m3u8 播放列表最大读取字节数
 * @author elaina
 */
public record ScriptExecutionLimits(
        long statementLimit,
        long timeoutMillis,
        long httpTimeoutMillis,
        int maxBodySize,
        int egressMaxRequestsPerExecution,
        double egressMaxPerHostPerSecond,
        int imageProxyMaxBytes,
        int mediaPlaylistMaxBytes) {

    public static final ScriptExecutionLimits DEFAULT = new ScriptExecutionLimits(
            ScriptLimits.STATEMENT_LIMIT,
            ScriptLimits.TIMEOUT_MILLIS,
            ScriptLimits.HTTP_TIMEOUT_MILLIS,
            ScriptLimits.MAX_BODY_SIZE,
            ScriptLimits.EGRESS_MAX_REQUESTS_PER_EXECUTION,
            ScriptLimits.EGRESS_MAX_PER_HOST_PER_SECOND,
            ScriptLimits.IMAGE_PROXY_MAX_BYTES,
            ScriptLimits.MEDIA_PLAYLIST_MAX_BYTES);

    public ScriptExecutionLimits withStatementLimit(long value) {
        return new ScriptExecutionLimits(value, timeoutMillis, httpTimeoutMillis, maxBodySize,
                egressMaxRequestsPerExecution, egressMaxPerHostPerSecond,
                imageProxyMaxBytes, mediaPlaylistMaxBytes);
    }

    public ScriptExecutionLimits withTimeoutMillis(long value) {
        return new ScriptExecutionLimits(statementLimit, value, httpTimeoutMillis, maxBodySize,
                egressMaxRequestsPerExecution, egressMaxPerHostPerSecond,
                imageProxyMaxBytes, mediaPlaylistMaxBytes);
    }

    public ScriptExecutionLimits withMaxBodySize(int value) {
        return new ScriptExecutionLimits(statementLimit, timeoutMillis, httpTimeoutMillis, value,
                egressMaxRequestsPerExecution, egressMaxPerHostPerSecond,
                imageProxyMaxBytes, mediaPlaylistMaxBytes);
    }

    public ScriptExecutionLimits withEgressMaxPerHostPerSecond(double value) {
        return new ScriptExecutionLimits(statementLimit, timeoutMillis, httpTimeoutMillis, maxBodySize,
                egressMaxRequestsPerExecution, value, imageProxyMaxBytes, mediaPlaylistMaxBytes);
    }
}
