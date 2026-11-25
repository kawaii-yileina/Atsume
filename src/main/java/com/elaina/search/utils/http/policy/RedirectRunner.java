package com.elaina.search.utils.http.policy;

import java.io.IOException;
import java.net.URI;
import java.util.function.UnaryOperator;

/**
 * 通用重定向执行器。
 *
 * 它只负责“跳转这件事”：判断状态码、解析 Location、控制跳数、每一跳重新校验地址。
 * 真正怎么发请求、带什么请求头、怎么读响应，由调用方通过 {@link Exchange} 决定。
 *
 * 这样拆的原因是：四套手写循环里，真正会变的只有“跳转规则”；
 * 请求细节各不相同且本来就不该统一。规则放这里，细节留在各自客户端。
 *
 * 达到跳数上限或收到没有 Location 的 3xx 时，不做判断，原样返回最后一次响应，
 * 由调用方决定是报错还是把 3xx 当结果——各场景的历史行为不同，不能在这里一刀切。
 *
 * @param <T> 响应体类型
 *
 * @author elaina
 */
public final class RedirectRunner {

    private RedirectRunner() {
    }

    /**
     * 发一跳请求。previousStatus 是上一跳的状态码，首跳为 null，
     * 调用方据此决定 301/302/303 是否要把 POST 改成 GET。
     */
    @FunctionalInterface
    public interface Exchange<T> {

        Response<T> send(URI uri, int hop, Integer previousStatus)
                throws IOException, InterruptedException;
    }

    /**
     * 一跳的响应：状态码、Location（没有则为 null）、业务响应体
     */
    public record Response<T>(int status, String location, T body) {
    }

    /**
     * 最终落点：实际请求的地址和最后一跳响应
     */
    public record Outcome<T>(URI uri, Response<T> response) {
    }

    /**
     * 沿重定向链请求，直到非跳转状态、缺少 Location 或达到跳数上限
     *
     * @param start 起始地址（已校验）
     * @param policy 跳数规则
     * @param revalidate 每一跳的目标地址重新校验；返回校验后的 URI，不能跳过
     * @param exchange 实际发请求的动作
     */
    public static <T> Outcome<T> follow(URI start, RedirectPolicy policy,
                                        UnaryOperator<URI> revalidate,
                                        Exchange<T> exchange) throws IOException, InterruptedException {
        URI current = start;
        Integer previousStatus = null;
        for (int hop = 0; hop <= policy.maxHops(); hop++) {
            Response<T> response = exchange.send(current, hop, previousStatus);
            if (!RedirectPolicy.isRedirect(response.status()) || hop == policy.maxHops()) {
                return new Outcome<>(current, response);
            }
            if (response.location() == null || response.location().isBlank()) {
                return new Outcome<>(current, response);
            }
            URI next = current.resolve(response.location().trim());
            // 每一跳都重新过白名单和 SSRF：只校验首跳会让重定向变成绕过手段
            current = revalidate == null ? next : revalidate.apply(next);
            previousStatus = response.status();
        }
        // 循环内已覆盖所有情况，这里只是让编译器知道方法一定会返回
        throw new IllegalStateException("重定向执行器状态异常");
    }
}
