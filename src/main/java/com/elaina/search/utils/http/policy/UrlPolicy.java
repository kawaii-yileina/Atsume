package com.elaina.search.utils.http.policy;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
/**
 * 一次 URL 校验的全部规则。
 *
 * 把规则装进对象，而不是写死在每个调用方里：
 * 以后新增一个“导出图片”场景，只需要声明一份策略；
 * 以后要求所有场景都禁止 http，也只需要改这里的默认值或调用方的策略，
 * 不需要再去改 9 个 checkUrl。
 *
 * @author elaina
 */
public final class UrlPolicy {

    private final Set<String> schemes;

    /**
     * 是否把 http 自动升级成 https（图集、脚本沙箱一直这么做）
     */
    private final boolean upgradeHttpToHttps;

    /**
     * 是否要求主机解析后必须是公网地址
     */
    private final boolean requirePublicAddress;

    /**
     * 主机白名单判定；返回 true 表示放行
     */
    private final Predicate<String> hostRule;

    private final UrlMessages messages;

    private UrlPolicy(Builder builder) {
        this.schemes = Set.copyOf(builder.schemes);
        this.upgradeHttpToHttps = builder.upgradeHttpToHttps;
        this.requirePublicAddress = builder.requirePublicAddress;
        this.hostRule = builder.hostRule;
        this.messages = builder.messages;
    }

    public static Builder builder(UrlMessages messages) {
        return new Builder(messages);
    }

    public Set<String> schemes() {
        return schemes;
    }

    public boolean upgradeHttpToHttps() {
        return upgradeHttpToHttps;
    }

    public boolean requirePublicAddress() {
        return requirePublicAddress;
    }

    public Predicate<String> hostRule() {
        return hostRule;
    }

    public UrlMessages messages() {
        return messages;
    }

    public static final class Builder {

        private final UrlMessages messages;

        private Set<String> schemes = Set.of("http", "https");

        private boolean upgradeHttpToHttps;

        private boolean requirePublicAddress = true;

        private Predicate<String> hostRule = host -> true;

        private Builder(UrlMessages messages) {
            if (messages == null) {
                throw new IllegalStateException("URL 校验文案不能为空");
            }
            this.messages = messages;
        }

        /**
         * 只允许 https，例如搜索引擎抓取
         */
        public Builder httpsOnly() {
            this.schemes = Set.of("https");
            return this;
        }

        /**
         * 把 http 自动升级成 https，再按升级后的地址校验和请求
         */
        public Builder upgradeHttpToHttps() {
            this.upgradeHttpToHttps = true;
            return this;
        }

        /**
         * 跳过公网地址检查；只用于目标完全由代码写死的场景
         */
        public Builder skipPublicAddressCheck() {
            this.requirePublicAddress = false;
            return this;
        }

        /**
         * 主机白名单判定
         */
        public Builder hostRule(Predicate<String> hostRule) {
            this.hostRule = hostRule == null ? host -> true : hostRule;
            return this;
        }

        public UrlPolicy build() {
            return new UrlPolicy(this);
        }
    }

    /**
     * 判断主机是否命中白名单时统一小写，避免大小写差异绕过
     */
    public static String normalizeHost(String host) {
        return host == null ? "" : host.toLowerCase(Locale.ROOT);
    }
}
