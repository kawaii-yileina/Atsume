package com.elaina.search.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本沙箱配置（nexus.script.*）
 * <p>数据源插件脚本（GraalJS）的执行与安全约束全部集中于此。</p>
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "nexus.script")
public class ScriptProperties {

    /**
     * 脚本引擎总开关（关闭后脚本数据源整体下线，回退纯 Java 数据源）
     */
    private boolean enabled = true;

    /**
     * 外部脚本目录（绝对路径）；默认空 = 仅加载内置脚本，热加载面关闭
     */
    private String externalDir = "";

    /**
     * 单次脚本执行的语句数上限（防死循环/资源耗尽）
     */
    private long statementLimit = 2_000_000L;

    /**
     * 单次脚本执行超时（毫秒），超时强制中断脚本线程
     */
    private long timeoutMillis = 10_000L;

    /**
     * 脚本内 HTTP 请求的域名白名单（SSRF 防护；不在名单内的域名直接拒绝）
     */
    private List<String> allowedHosts = new ArrayList<>(DefaultHosts.ALL);

    /**
     * 单次 HTTP 响应体大小上限（字节），默认 5MB
     */
    private int maxBodySize = 5 * 1024 * 1024;

    /**
     * 脚本 HTTP 连接/读取超时（毫秒）
     */
    private long httpTimeoutMillis = 10_000L;

    /**
     * 出站代理地址（danbooru/pixiv/telegraph 等源在国内直连不通时必填）；
     * 空 = 直连。Docker 场景通常为 host.docker.internal
     */
    private String proxyHost = "";

    /**
     * 出站代理端口（proxyHost 非空时生效，如 Clash 7890）
     */
    private int proxyPort = 0;

    /**
     * 内置白名单：A2 规划的三类插画源及其 CDN
     */
    public static final class DefaultHosts {

        private DefaultHosts() {
        }

        public static final List<String> ALL = List.of(
                // booru 系
                "api.danbooru.donmai.us", "cdn.donmai.us", "safebooru.donmai.us",
                "safebooru.org", "yande.re", "konachan.com", "konachan.net",
                // telegraph 图集
                "telegra.ph",
                // cosplay 图集聚合站（WordPress，wp-json 官方接口）
                "cosplaytele.com",
                // pixiv 官方（Cookie 由用户可选提供）
                "www.pixiv.net", "i.pximg.net");
    }
}
