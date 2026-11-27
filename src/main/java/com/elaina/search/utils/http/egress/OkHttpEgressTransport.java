package com.elaina.search.utils.http.egress;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import com.elaina.search.utils.http.PinnedDns;
import com.elaina.search.utils.http.SafeHttpClientFactory;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 基于 OkHttp 的出网实现。
 *
 * 使用 {@link SafeHttpClientFactory} 构造客户端，DNS 解析由 {@link PinnedDns} 负责：
 * 解析结果先校验为公网地址，再把同一批地址交给连接，DNS 重绑定无法在校验后换到内网。
 *
 * @author elaina
 */
public final class OkHttpEgressTransport implements EgressTransport {

    private final OkHttpClient client;

    private OkHttpEgressTransport(OkHttpClient client) {
        this.client = client;
    }

    /**
     * 普通请求：整次调用受超时限制。
     */
    public static EgressTransport forRequests(long timeoutMillis, String proxyMode,
                                             String proxyHost, int proxyPort,
                                             Collection<String> proxyBypassHosts) {
        return new OkHttpEgressTransport(SafeHttpClientFactory.create(
                timeoutMillis, proxyMode, proxyHost, proxyPort, proxyBypassHosts));
    }

    /**
     * 流式请求：视频这类长连接没有整体超时，只在建连阶段限时。
     */
    public static EgressTransport forStreaming(long connectTimeoutMillis, String proxyMode,
                                               String proxyHost, int proxyPort,
                                               Collection<String> proxyBypassHosts) {
        return new OkHttpEgressTransport(SafeHttpClientFactory.createStreaming(
                connectTimeoutMillis, proxyMode, proxyHost, proxyPort, proxyBypassHosts));
    }

    @Override
    public EgressResponse send(EgressRequest request) throws IOException {
        Request okRequest = toOkHttpRequest(request);
        Response response = client.newCall(okRequest).execute();
        ResponseBody responseBody = response.body();
        if (responseBody == null) {
            response.close();
            return new EgressResponse(response.code(), headers(response), InputStream.nullInputStream());
        }
        // 不能在这里 try-with-resources：响应体要交给调用方继续读，关闭 response 会提前断流。
        return new EgressResponse(response.code(), headers(response), responseBody.byteStream());
    }

    private Request toOkHttpRequest(EgressRequest request) {
        Request.Builder builder = new Request.Builder().url(request.uri().toString());
        Map<String, String> headers = request.headers();
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            builder.header(entry.getKey(), entry.getValue());
        }
        String method = request.method();
        if ("GET".equals(method)) {
            builder.get();
        } else if ("HEAD".equals(method)) {
            builder.head();
        } else {
            builder.method(method, requestBody(request, headers));
        }
        return builder.build();
    }

    private RequestBody requestBody(EgressRequest request, Map<String, String> headers) {
        byte[] body = request.body();
        byte[] payload = body == null ? new byte[0] : body;
        String contentType = headers.get("Content-Type");
        MediaType mediaType = contentType == null ? null : MediaType.parse(contentType);
        return RequestBody.create(payload, mediaType);
    }

    private Map<String, String> headers(Response response) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String name : response.headers().names()) {
            String key = name.toLowerCase(Locale.ROOT);
            String value = response.header(name);
            result.putIfAbsent(key, value == null ? "" : value);
        }
        return Map.copyOf(result);
    }
}
