package com.elaina.search.utils.http.policy;

/**
 * URL 未通过安全校验。
 *
 * 这是一个“只描述事实”的异常：不绑定 HTTP 错误码，也不绑定业务异常类型。
 * 调用方拿到它之后自己决定是转成 {@code BusinessException}、脚本执行异常，
 * 还是像浏览器回退那样记一条日志然后返回 null。
 *
 * @author elaina
 */
public final class UrlRejectedException extends RuntimeException {

    /**
     * 拒绝原因
     */
    public enum Reason {

        /**
         * 空字符串或只有空白
         */
        EMPTY(Category.INVALID),

        /**
         * 不是合法 URI
         */
        MALFORMED(Category.INVALID),

        /**
         * 协议不在允许范围内
         */
        SCHEME(Category.INVALID),

        /**
         * 没有主机名，例如相对地址被直接传进来
         */
        MISSING_HOST(Category.INVALID),

        /**
         * 主机不在当前场景的白名单内
         */
        HOST_NOT_ALLOWED(Category.FORBIDDEN),

        /**
         * 主机解析到内网、环回、元数据或其它保留地址
         */
        PRIVATE_ADDRESS(Category.FORBIDDEN);

        private final Category category;

        Reason(Category category) {
            this.category = category;
        }

        public Category category() {
            return category;
        }
    }

    /**
     * 原因分类，只用于帮助调用方选错误码
     */
    public enum Category {
        INVALID,
        FORBIDDEN
    }

    private final Reason reason;

    private final String host;

    public UrlRejectedException(String message, Reason reason, String host) {
        super(message);
        this.reason = reason;
        this.host = host;
    }

    public Reason reason() {
        return reason;
    }

    public String host() {
        return host;
    }

    /**
     * 是否属于“主机不允许”类问题，调用方可据此返回 403 而不是参数错误
     */
    public boolean forbidden() {
        return reason.category() == Category.FORBIDDEN;
    }
}
