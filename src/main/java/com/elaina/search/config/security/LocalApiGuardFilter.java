package com.elaina.search.config.security;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.elaina.search.common.ErrorCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 本地接口守卫：给只监听回环地址的后端补上真正的身份与来源校验。
 *
 * 威胁模型不是“局域网访问”，而是：
 * 1. 恶意网页通过 DNS rebinding 把自己的域名解析到 127.0.0.1，再用同源 fetch 调用接口；
 * 2. 本机其它进程直接读写收藏、AI 配置和脚本全文；
 * 3. 普通 HTML 表单发起的 CSRF 请求。
 *
 * 对应三层校验：
 * - 传输层：RemoteAddr、Host、Origin、Sec-Fetch-Site 必须都是本机；
 * - 身份层：业务接口要求启动器注入的 X-Atsume-Token，令牌每次启动重新生成；
 * - 生命周期层：/system/shutdown 只接受实例文件里的关闭密钥，供启动器清理遗留进程。
 *
 * 唯一豁免业务令牌的是 /system/ready：它只执行一次 SELECT 1，
 * 不返回任何业务数据，启动器需要在拿到令牌之前判断后端是否可用。
 *
 * @author elaina
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class LocalApiGuardFilter extends OncePerRequestFilter {

    public static final String TOKEN_HEADER = "X-Atsume-Token";

    public static final String SHUTDOWN_KEY_HEADER = "X-Atsume-Shutdown-Key";

    /** 健康探针：不包含业务数据，允许无令牌访问。 */
    static final String READY_PATH = "/system/ready";

    /** 关闭接口：改用实例文件里的关闭密钥校验。 */
    static final String SHUTDOWN_PATH = "/system/shutdown";

    private static final Logger log = LoggerFactory.getLogger(LocalApiGuardFilter.class);

    private static final Set<String> LOOPBACK_HOSTS =
            Set.of("127.0.0.1", "localhost", "::1", "0:0:0:0:0:0:0:1");

    private static final Set<String> SAFE_FETCH_SITES = Set.of("none", "same-origin");

    private final LocalApiProperties properties;

    private final BackendInstanceFile instanceFile;

    public LocalApiGuardFilter(LocalApiProperties properties, BackendInstanceFile instanceFile) {
        this.properties = properties;
        this.instanceFile = instanceFile;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String rejection = checkTransport(request);
        if (rejection != null) {
            log.warn("拒绝本地接口请求：{} {} 来自 {}，原因：{}",
                    request.getMethod(), request.getRequestURI(), request.getRemoteAddr(), rejection);
            reject(response, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN_ERROR.getCode(), rejection);
            return;
        }

        String path = request.getServletPath();
        if (READY_PATH.equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }
        if (SHUTDOWN_PATH.equals(path)) {
            if (!secretMatches(instanceFile.getShutdownKey(), request.getHeader(SHUTDOWN_KEY_HEADER))) {
                log.warn("拒绝关闭请求：关闭密钥不正确，来自 {}", request.getRemoteAddr());
                reject(response, HttpStatus.FORBIDDEN, ErrorCode.FORBIDDEN_ERROR.getCode(),
                        "关闭本地服务的凭据不正确");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        String expectedToken = properties.getToken();
        if (expectedToken == null || expectedToken.isBlank()) {
            // 没有令牌说明后端不是由桌面启动器拉起的，例如误用了旧脚本或手工 java -jar。
            // 这时必须整体拒绝，不能把“没配置”当成“不需要校验”。
            log.error("未收到 ATSUME_LOCAL_TOKEN，本地接口已拒绝全部业务请求");
            reject(response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED_ERROR.getCode(),
                    "本地服务未配置访问令牌，请通过 Atsume 主程序启动");
            return;
        }
        if (!secretMatches(expectedToken, request.getHeader(TOKEN_HEADER))) {
            log.warn("拒绝本地接口请求：{} {} 令牌无效，来自 {}",
                    request.getMethod(), request.getRequestURI(), request.getRemoteAddr());
            reject(response, HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED_ERROR.getCode(),
                    "本地接口令牌无效，请通过 Atsume 主程序访问");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 传输层校验：连接来源、Host、Origin 和浏览器跨站标记。
     *
     * 即使 server.address 被误配成 0.0.0.0，RemoteAddr 也会拦住外部连接；
     * Host 校验拦住 DNS rebinding；Sec-Fetch-Site 拦住普通浏览器的跨站子资源请求。
     *
     * @return 拒绝原因；为 null 表示通过
     */
    private String checkTransport(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr != null && !remoteAddr.isBlank()
                && !LOOPBACK_HOSTS.contains(remoteAddr.toLowerCase(Locale.ROOT))) {
            return "只接受本机回环地址的请求";
        }

        String hostHeader = request.getHeader("Host");
        if (hostHeader == null || hostHeader.isBlank()) {
            return "缺少 Host 请求头";
        }
        String host = extractHost(hostHeader);
        if (host == null || !LOOPBACK_HOSTS.contains(host)) {
            return "Host 请求头不是本机回环地址";
        }

        String origin = request.getHeader("Origin");
        if (origin != null && !origin.isBlank()) {
            String originHost = extractHostFromOrigin(origin);
            if (originHost == null || !LOOPBACK_HOSTS.contains(originHost)) {
                return "请求来源不是本机页面";
            }
        }

        String fetchSite = request.getHeader("Sec-Fetch-Site");
        if (fetchSite != null && !fetchSite.isBlank()
                && !SAFE_FETCH_SITES.contains(fetchSite.trim().toLowerCase(Locale.ROOT))) {
            return "浏览器跨站请求被拒绝";
        }
        return null;
    }

    /**
     * 解析 Host 头里的主机名：支持 IPv6 的方括号写法，解析失败返回 null。
     *
     * Java 的 URI.getHost() 对 IPv6 字面量会保留方括号（如 [::1]），
     * 这里统一去掉，后面按不带括号的形式比较。
     */
    private static String extractHost(String hostHeader) {
        try {
            String host = URI.create("http://" + hostHeader.trim()).getHost();
            return normalizeHost(host);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 解析 Origin 头：只接受 http/https 且主机是回环地址的页面。
     * Origin 为 "null"（沙箱 iframe、本地文件）时同样拒绝。
     */
    private static String extractHostFromOrigin(String origin) {
        try {
            URI uri = URI.create(origin.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return null;
            }
            return normalizeHost(uri.getHost());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        return normalized;
    }

    /**
     * 常量时间比较，避免通过响应时间猜测令牌。
     */
    private static boolean secretMatches(String expected, String actual) {
        if (expected == null || expected.isBlank() || actual == null || actual.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 以统一的 JSON 结构返回拒绝原因，客户端能直接展示 message。
     */
    private static void reject(HttpServletResponse response, HttpStatus status,
                               int code, String message) throws IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"code\":" + code + ",\"data\":null,\"message\":\""
                + message + "\"}");
    }
}
