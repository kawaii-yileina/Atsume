package com.elaina.search.quality.health;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLException;

import com.elaina.search.script.health.ScriptFailureKind;
import com.elaina.search.utils.http.NetUtils;

import org.springframework.stereotype.Component;

/**
 * 脚本失败分类：把异常类型和已有错误文案折算成用户能理解的六类原因。
 *
 * 分类只在这里做，调用方不再各自判断 message；文案变化时只需改这一处和测试。
 *
 * @author elaina
 */
@Component
public class ScriptFailureClassifier {

    /**
     * 错误摘要最大长度：够看清原因，又不会把整段堆栈塞进数据库
     */
    private static final int MAX_REASON_LENGTH = 500;

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s,;]+");

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(cookie|token|authorization|api[_-]?key|access[_-]?key|secret)\\s*[=:]\\s*[^\\s,;]+");

    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._\\-]+");

    /**
     * 分类结果；verification=true 时表示这是人机验证，不应计入失败。
     */
    public record Classification(ScriptFailureKind kind, String reason, boolean verification) {
    }

    public Classification classify(RuntimeException error) {
        String message = collectMessages(error);
        String normalized = message.toLowerCase(Locale.ROOT);

        if (normalized.contains("需要人工验证") || normalized.contains("需要验证")) {
            return new Classification(ScriptFailureKind.AUTH, sanitize(message), true);
        }

        // 脚本自身超时/死循环优先于网络判断，否则会被误报成用户网络问题
        if (normalized.contains("脚本执行超时") || normalized.contains("语句数超限")
                || normalized.contains("未完成的 promise") || normalized.contains("脚本执行被中断")
                || normalized.contains("脚本编译失败")) {
            return new Classification(ScriptFailureKind.SCRIPT, sanitize(message), false);
        }

        if (hasNetworkCause(error) || normalized.contains("连接超时")
                || normalized.contains("connect timed out") || normalized.contains("unknownhost")
                || normalized.contains("connection refused") || normalized.contains("代理不可用")
                || normalized.contains("dns")) {
            return new Classification(ScriptFailureKind.NETWORK, sanitize(message), false);
        }

        if (normalized.contains("过于频繁") || normalized.contains("429")
                || normalized.contains("too many requests") || normalized.contains("限流")) {
            return new Classification(ScriptFailureKind.RATE_LIMIT, sanitize(message), false);
        }

        if (normalized.contains("401") || normalized.contains("403")
                || normalized.contains("需要登录") || normalized.contains("无权访问")
                || normalized.contains("cookie") || normalized.contains("凭据")) {
            return new Classification(ScriptFailureKind.AUTH, sanitize(message), false);
        }

        if (normalized.contains("必须返回对象") || normalized.contains("缺少可执行的")
                || normalized.contains("未返回结果") || normalized.contains("解析")
                || normalized.contains("结构")) {
            return new Classification(ScriptFailureKind.PARSE, sanitize(message), false);
        }

        if (normalized.contains("脚本") || normalized.contains("polyglot")
                || normalized.contains("执行失败") || normalized.contains("运行错误")) {
            return new Classification(ScriptFailureKind.SCRIPT, sanitize(message), false);
        }

        if (normalized.contains("status=") || normalized.contains("status ")
                || normalized.contains("5xx") || normalized.contains("4xx")
                || normalized.contains("http 4") || normalized.contains("http 5")) {
            return new Classification(ScriptFailureKind.SITE, sanitize(message), false);
        }

        return new Classification(ScriptFailureKind.UNKNOWN, sanitize(message), false);
    }

    /**
     * 合并异常链上的 message，便于识别“脚本 HTTP 请求失败”背后的 ConnectException。
     */
    private String collectMessages(Throwable error) {
        StringBuilder builder = new StringBuilder();
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 6) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                if (builder.length() > 0) {
                    builder.append(" | ");
                }
                builder.append(current.getMessage());
            }
            current = current.getCause();
            depth++;
        }
        return builder.length() == 0 ? "未知错误" : builder.toString();
    }

    private boolean hasNetworkCause(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 6) {
            if (current instanceof UnknownHostException
                    || current instanceof ConnectException
                    || current instanceof SocketTimeoutException
                    || current instanceof HttpTimeoutException
                    || current instanceof SSLException) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    /**
     * 脱敏：URL 只保留协议和域名，常见密钥字段与 Bearer Token 一律替换。
     */
    String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "未知错误";
        }
        Matcher urlMatcher = URL_PATTERN.matcher(raw);
        StringBuffer masked = new StringBuffer();
        while (urlMatcher.find()) {
            urlMatcher.appendReplacement(masked, Matcher.quoteReplacement(NetUtils.maskUrl(urlMatcher.group())));
        }
        urlMatcher.appendTail(masked);
        String noSecret = SECRET_PATTERN.matcher(masked.toString()).replaceAll("$1=***");
        noSecret = BEARER_PATTERN.matcher(noSecret).replaceAll("Bearer ***");
        return noSecret.length() <= MAX_REASON_LENGTH
                ? noSecret : noSecret.substring(0, MAX_REASON_LENGTH);
    }
}
