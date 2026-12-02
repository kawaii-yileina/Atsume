package com.elaina.search.script.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次脚本执行期间收集的 HTTP 证据。
 *
 * 脚本可能把 429/503 吞掉后返回空数组，只看最终结果无法判断是脚本解析错了
 * 还是源站不可用。这里记录每次请求的主机、路径、状态码、内容类型和响应长度，
 * 供沙箱实测归因和按路径熔断使用。
 *
 * @author elaina
 */
public class ScriptHttpEvidence {

    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());

    private volatile int networkFailureCount;

    private volatile int lastBodyLength;

    private volatile String lastContentType;

    private volatile String lastRequestHost;

    /**
     * 记录一次完成的请求；没有路径时按主机级证据处理
     */
    public void record(String host, int status, String body, String contentType) {
        record(host, "", status, body, contentType);
    }

    /**
     * 记录一次完成的请求，并保留请求路径。
     *
     * 路径用于区分“整个站点不可用”和“某个接口被限流”：
     * 同一个主机下不同路径的 429/503 不应互相熔断。
     */
    public void record(String host, String path, int status, String body, String contentType) {
        record(host, path, "", status, body, contentType);
    }

    /**
     * 记录一次完成的请求，保留路径和已脱敏的查询串。
     *
     * 查询串用于区分 /?s=关键词 这类搜索入口和真正的首页；敏感参数由调用方先脱敏。
     */
    public void record(String host, String path, String query, int status, String body,
                       String contentType) {
        int bodyLength = body == null ? 0 : body.length();
        requests.add(new Request(host, path == null ? "" : path,
                query == null ? "" : query, status, contentType, bodyLength));
        lastBodyLength = bodyLength;
        lastContentType = contentType;
        lastRequestHost = host;
    }

    /**
     * 记录一次完成的请求，不区分主机
     */
    public void record(int status, String body, String contentType) {
        record(null, "", status, body, contentType);
    }

    /**
     * 记录一次连接失败（没有拿到状态码）
     */
    public void recordNetworkFailure() {
        networkFailureCount++;
    }

    public int requestCount() {
        synchronized (requests) {
            return requests.size() + networkFailureCount;
        }
    }

    public int networkFailureCount() {
        return networkFailureCount;
    }

    public int lastBodyLength() {
        return lastBodyLength;
    }

    public String lastRequestHost() {
        return lastRequestHost;
    }

    public List<Request> requests() {
        synchronized (requests) {
            return List.copyOf(requests);
        }
    }

    /**
     * 所有拿到状态码的请求，按主机分组，供只需要主机维度的调用方使用
     */
    public List<HostStatus> statusesByHost() {
        synchronized (requests) {
            return requests.stream()
                    .map(request -> new HostStatus(request.host(), request.status()))
                    .toList();
        }
    }

    /**
     * 所有拿到状态码的请求，保留路径，供按路径熔断使用
     */
    public List<RequestStatus> statusesByRequest() {
        synchronized (requests) {
            return requests.stream()
                    .map(request -> new RequestStatus(request.host(), request.path(),
                            request.query(), request.status()))
                    .toList();
        }
    }

    public boolean hasStatus(int status) {
        synchronized (requests) {
            return requests.stream().anyMatch(request -> request.status() == status);
        }
    }

    /**
     * 是否有任意一次请求处于 2xx
     */
    public boolean hasSuccessStatus() {
        synchronized (requests) {
            return requests.stream()
                    .anyMatch(request -> request.status() >= 200 && request.status() < 300);
        }
    }

    /**
     * 是否拿到过有内容的 2xx 文本/JSON 响应，说明页面本身能正常返回
     */
    public boolean looksLikeNormalResponse() {
        synchronized (requests) {
            boolean normalResponse = requests.stream()
                    .anyMatch(request -> request.status() >= 200 && request.status() < 300
                            && request.bodyLength() > 0
                            && isTextContent(request.contentType()));
            return normalResponse && networkFailureCount == 0;
        }
    }

    private boolean isTextContent(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return true;
        }
        String lower = contentType.toLowerCase();
        return lower.startsWith("text/") || lower.contains("json") || lower.contains("xml");
    }

    /**
     * 一次请求的证据
     *
     * @param host        请求主机；未知时为 null
     * @param path        请求路径；未知时为空串
     * @param query       已脱敏的查询串；没有时为空串
     * @param status      HTTP 状态码
     * @param contentType 响应内容类型
     * @param bodyLength  响应体长度
     */
    public record Request(String host, String path, String query, int status,
                          String contentType, int bodyLength) {
    }

    /**
     * 主机与状态码
     */
    public record HostStatus(String host, int status) {
    }

    /**
     * 主机、路径、已脱敏查询串与状态码
     */
    public record RequestStatus(String host, String path, String query, int status) {
    }
}
