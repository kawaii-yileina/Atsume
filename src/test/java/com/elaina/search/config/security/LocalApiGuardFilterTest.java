package com.elaina.search.config.security;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本地接口守卫的行为约定：没有令牌、来源不对、Host 不对都必须被拒绝，
 * 只有启动器自己发出的回环请求可以通过。
 */
class LocalApiGuardFilterTest {

    private static final String TOKEN = "test-session-token";

    private static final String LOCAL_HOST = "127.0.0.1:17890";

    @TempDir
    Path tempDir;

    private BackendInstanceFile instanceFile;

    private LocalApiGuardFilter filter;

    @BeforeEach
    void setUp() {
        LocalApiProperties instanceProperties = new LocalApiProperties();
        instanceProperties.setInstanceFile(tempDir.resolve("backend.json").toString());
        instanceFile = new BackendInstanceFile(instanceProperties);
        filter = createFilter(TOKEN);
    }

    @Test
    void 合法令牌与本机来源可以访问业务接口() throws Exception {
        MockHttpServletRequest request = authorizedRequest("/script/list");

        MockHttpServletResponse response = doFilter(request);

        assertEquals(200, response.getStatus());
        assertNotNull(request.getAttribute("filter.chain.reached"), "请求应到达后续过滤器");
    }

    @Test
    void 缺少令牌返回401并给出统一错误体() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(401, response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("\"code\":40100"), body);
        assertTrue(body.contains("令牌"), body);
    }

    @Test
    void 令牌错误同样返回401() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN + "-wrong");

        MockHttpServletResponse response = doFilter(request);

        assertEquals(401, response.getStatus());
    }

    @Test
    void 后端没有收到令牌时拒绝全部业务请求() throws Exception {
        LocalApiGuardFilter filterWithoutToken = createFilter("");

        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, "");

        MockHttpServletResponse response = doFilter(filterWithoutToken, request);

        assertEquals(401, response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("未配置访问令牌"), body);
    }

    @Test
    void Host不是回环地址时返回403() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", "evil.example:17890");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("Host"), body);
    }

    @Test
    void 缺少Host头时返回403() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    @Test
    void 跨站Origin返回403() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader("Origin", "https://evil.example");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    @Test
    void 本机Origin可以访问() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader("Origin", "http://127.0.0.1:17890");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(200, response.getStatus());
    }

    @Test
    void Origin为null时拒绝() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader("Origin", "null");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    @Test
    void 浏览器标记为跨站时返回403() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader("Sec-Fetch-Site", "cross-site");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    @Test
    void 非回环来源地址返回403() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.setRemoteAddr("192.168.1.20");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    @Test
    void IPv6回环Host可以通过() throws Exception {
        MockHttpServletRequest request = baseRequest("/script/list");
        request.addHeader("Host", "[::1]:17890");
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(200, response.getStatus());
    }

    @Test
    void 就绪探针不需要令牌() throws Exception {
        MockHttpServletRequest request = baseRequest("/system/ready");
        request.addHeader("Host", LOCAL_HOST);

        MockHttpServletResponse response = doFilter(request);

        assertEquals(200, response.getStatus());
    }

    @Test
    void 关闭接口只认实例文件里的关闭密钥() throws Exception {
        MockHttpServletRequest request = shutdownRequest(instanceFile.getShutdownKey());

        MockHttpServletResponse response = doFilter(request);

        assertEquals(200, response.getStatus(), "正确关闭密钥应放行");
    }

    @Test
    void 关闭密钥错误时返回403() throws Exception {
        MockHttpServletRequest request = shutdownRequest("wrong-key");

        MockHttpServletResponse response = doFilter(request);

        assertEquals(403, response.getStatus());
    }

    private LocalApiGuardFilter createFilter(String token) {
        LocalApiProperties properties = new LocalApiProperties();
        properties.setToken(token);
        return new LocalApiGuardFilter(properties, instanceFile);
    }

    private MockHttpServletRequest shutdownRequest(String shutdownKey) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/system/shutdown");
        request.setContextPath("/api");
        request.setServletPath("/system/shutdown");
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader(LocalApiGuardFilter.SHUTDOWN_KEY_HEADER, shutdownKey);
        return request;
    }

    /**
     * 只有协议层信息、不带 Host 和令牌的请求，具体测试按需补头。
     */
    private MockHttpServletRequest baseRequest(String servletPath) {
        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/api" + servletPath);
        request.setContextPath("/api");
        request.setServletPath(servletPath);
        request.setRemoteAddr("127.0.0.1");
        return request;
    }

    private MockHttpServletRequest authorizedRequest(String servletPath) {
        MockHttpServletRequest request = baseRequest(servletPath);
        request.addHeader("Host", LOCAL_HOST);
        request.addHeader(LocalApiGuardFilter.TOKEN_HEADER, TOKEN);
        return request;
    }

    private MockHttpServletResponse doFilter(MockHttpServletRequest request) throws Exception {
        return doFilter(filter, request);
    }

    private MockHttpServletResponse doFilter(LocalApiGuardFilter target,
                                             MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        target.doFilter(request, response, chain);
        if (chain.getRequest() != null) {
            request.setAttribute("filter.chain.reached", Boolean.TRUE);
        }
        return response;
    }
}
