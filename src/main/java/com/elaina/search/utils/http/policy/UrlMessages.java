package com.elaina.search.utils.http.policy;

/**
 * URL 校验失败时的六种提示文案。
 *
 * 为什么不让规则类直接写死中文：不同调用方的措辞习惯不同，
 * 例如图集说“图集来源非法”，脚本说“脚本访问的域名不在白名单内”。
 * 给一个默认模板，个别调用方只覆盖需要改的那一条，避免每个调用方再写一遍完整的提示。
 *
 * 模板里的 {@code {host}} 会被替换成实际主机名。
 *
 * @author elaina
 */
public record UrlMessages(String empty, String malformed, String scheme, String missingHost,
                          String hostNotAllowed, String privateAddress) {

    /**
     * 以“主语”生成一套默认文案，例如 of("作品地址") 会生成“作品地址不能为空”。
     */
    public static UrlMessages of(String subject) {
        String prefix = subject == null || subject.isBlank() ? "地址" : subject;
        return new UrlMessages(
                prefix + "不能为空",
                prefix + "不合法",
                prefix + "协议不合法，仅支持 http 或 https",
                prefix + "缺少主机",
                prefix + "不在白名单内: {host}",
                prefix + "不能是内网或保留地址: {host}");
    }

    public UrlMessages withEmpty(String text) {
        return new UrlMessages(text, malformed, scheme, missingHost, hostNotAllowed, privateAddress);
    }

    public UrlMessages withMalformed(String text) {
        return new UrlMessages(empty, text, scheme, missingHost, hostNotAllowed, privateAddress);
    }

    public UrlMessages withScheme(String text) {
        return new UrlMessages(empty, malformed, text, missingHost, hostNotAllowed, privateAddress);
    }

    public UrlMessages withMissingHost(String text) {
        return new UrlMessages(empty, malformed, scheme, text, hostNotAllowed, privateAddress);
    }

    public UrlMessages withHostNotAllowed(String text) {
        return new UrlMessages(empty, malformed, scheme, missingHost, text, privateAddress);
    }

    public UrlMessages withPrivateAddress(String text) {
        return new UrlMessages(empty, malformed, scheme, missingHost, hostNotAllowed, text);
    }

    /**
     * 按原因取文案，并把主机名填进模板
     */
    public String render(UrlRejectedException.Reason reason, String host) {
        String template = switch (reason) {
            case EMPTY -> empty;
            case MALFORMED -> malformed;
            case SCHEME -> scheme;
            case MISSING_HOST -> missingHost;
            case HOST_NOT_ALLOWED -> hostNotAllowed;
            case PRIVATE_ADDRESS -> privateAddress;
        };
        return template.replace("{host}", host == null ? "" : host);
    }
}
