package com.elaina.search.utils.http.egress;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 一次出网请求。
 *
 * 把“要发什么”和“怎么发”分开：调用方只描述请求，真正建立连接统一交给
 * {@link EgressTransport}，这样所有用户可控地址都走同一套 DNS 固定策略，
 * 不会因为某个入口自己 new 一个 HttpClient 就绕过 SSRF 防护。
 *
 * @author elaina
 */
public record EgressRequest(String method, URI uri, Map<String, String> headers, byte[] body) {

    public EgressRequest {
        if (method == null || method.isBlank()) {
            throw new IllegalArgumentException("请求方法不能为空");
        }
        if (uri == null) {
            throw new IllegalArgumentException("请求地址不能为空");
        }
        method = method.trim().toUpperCase(Locale.ROOT);
        body = body == null ? null : body.clone();
        headers = copyHeaders(headers);
    }

    /**
     * 过滤空名/空值的请求头。
     *
     * 请求头来源里有脚本传入的 Map，直接 Map.copyOf 会因 null 值抛异常，
     * 这里保持“空值等同于不发送”的语义。
     */
    private static Map<String, String> copyHeaders(Map<String, String> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : source.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (name == null || name.isBlank() || value == null) {
                continue;
            }
            result.put(name, value);
        }
        return Collections.unmodifiableMap(result);
    }

    @Override
    public byte[] body() {
        return body == null ? null : body.clone();
    }

    public boolean hasBody() {
        return body != null;
    }
}
