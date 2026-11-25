package com.elaina.search.utils.http.policy;

/**
 * 重定向规则：哪些状态算跳转、跳几次、307/308 是否保留原方法。
 *
 * 这些规则以前分散在四套手写循环里，数值和状态集合各写一遍。
 * 收敛到这里之后，调整跳数或补充状态码只改一处。
 *
 * @author elaina
 */
public record RedirectPolicy(int maxHops) {

    public RedirectPolicy {
        if (maxHops < 0) {
            throw new IllegalStateException("重定向跳数不能为负数");
        }
    }

    public static RedirectPolicy of(int maxHops) {
        return new RedirectPolicy(maxHops);
    }

    /**
     * 是否是需要跟随的跳转状态
     */
    public static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303
                || status == 307 || status == 308;
    }

    /**
     * 307/308 要求保留原方法和请求体；301/302/303 按浏览器语义改成 GET
     */
    public static boolean keepsMethod(int status) {
        return status == 307 || status == 308;
    }
}
