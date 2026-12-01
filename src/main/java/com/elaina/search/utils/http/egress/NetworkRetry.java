package com.elaina.search.utils.http.egress;

import java.io.EOFException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import org.apache.commons.lang3.StringUtils;

/**
 * 网络失败分类。
 *
 * 连接被对端重置和站点整体不可达是两类问题：前者换个连接重试往往就成功，
 * 后者才说明站点宕机或网络不通。混在一起会把一次被截断的响应误判成源站故障。
 *
 * @author elaina
 */
public final class NetworkRetry {

    /**
     * 连接重置后的重试次数上限。重试只用于幂等请求，避免 POST 重复提交。
     */
    public static final int MAX_ATTEMPTS = 2;

    private NetworkRetry() {
    }

    /**
     * 连接被对端重置或提前关闭：可以换一条新连接重试。
     */
    public static boolean isConnectionReset(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SocketTimeoutException || current instanceof UnknownHostException
                    || current instanceof ConnectException || current instanceof NoRouteToHostException) {
                return false;
            }
            if (current instanceof SocketException || current instanceof EOFException) {
                return true;
            }
        }
        return false;
    }

    /**
     * 站点级不可达：DNS 解析失败、连接被拒绝、无路由或建立连接超时。
     *
     * 读取超时和连接重置不计入，它们只说明某条连接或某个地址失败。
     */
    public static boolean isHostUnreachable(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof UnknownHostException || current instanceof ConnectException
                    || current instanceof NoRouteToHostException) {
                return true;
            }
            if (current instanceof SocketTimeoutException
                    && StringUtils.containsIgnoreCase(current.getMessage(), "connect")) {
                return true;
            }
        }
        return false;
    }

    /**
     * 失败原因的简短可读描述，写日志和返回给模型时用。
     */
    public static String describe(Throwable error) {
        Throwable deepest = error;
        for (Throwable current = error; current != null; current = current.getCause()) {
            deepest = current;
        }
        if (deepest == null) {
            return "未知网络错误";
        }
        String message = StringUtils.defaultIfBlank(deepest.getMessage(), "");
        String type = deepest.getClass().getSimpleName();
        return StringUtils.isBlank(message) ? type : type + ": " + message;
    }
}
