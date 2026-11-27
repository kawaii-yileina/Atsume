package com.elaina.search.utils.http.egress;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;

/**
 * 出网响应：状态码、响应头（键统一小写）和尚未消费的响应体流。
 *
 * 响应体必须由调用方关闭；{@link #close()} 负责把底层连接归还连接池。
 *
 * @author elaina
 */
public record EgressResponse(int status, Map<String, String> headers, InputStream body)
        implements Closeable {

    /**
     * 取单个响应头；不存在时返回空字符串。
     */
    public String header(String name) {
        if (name == null) {
            return "";
        }
        String value = headers.get(name.toLowerCase(Locale.ROOT));
        return value == null ? "" : value;
    }

    public long contentLength() {
        String value = header("content-length");
        if (value.isBlank()) {
            return -1L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    @Override
    public void close() {
        if (body == null) {
            return;
        }
        try {
            body.close();
        } catch (IOException ignored) {
            // 关闭流失败不影响主流程，连接会由连接池超时回收
        }
    }
}
