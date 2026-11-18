package com.elaina.search.config.script;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本沙箱配置（nexus.script.*）
 * 数据源插件脚本（GraalJS）的执行与安全约束全部集中于此。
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
     * 外部技能目录（标准 SKILL.md 所在目录，可多个）；默认空 = 仅加载 classpath 内置技能
     */
    private List<String> skillDirs = new ArrayList<>();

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
     * 直连域名：即使配置了出站代理，这些域名也绕过代理。
     */
    private List<String> proxyBypassHosts = new ArrayList<>(List.of("agedm.io", "www.agedm.io"));

    /**
     * 凭据加密密钥（Base64 编码的 16/24/32 字节 AES 密钥）；空 = 凭据功能关闭
 * 生产环境务必走环境变量注入，禁止明文入库。
     */
    @lombok.ToString.Exclude
    private String credentialKey = "";

    /**
     * 图片代理总开关（§9.8：为 i.pximg.net 等校验 Referer/Cookie 的源注入看图人凭据）
     */
    private boolean imageProxyEnabled = true;

    /**
     * 图片代理单次响应体上限（字节）
     */
    private int imageProxyMaxBytes = 8 * 1024 * 1024;

    /**
     * 图片代理地址前缀（前端可访问前缀，默认 /api；反向代理挂载路径不同时调整）
     */
    private String imageProxyUrlPrefix = "/api";

    /**
     * 需凭据注入的图片主机 → 凭据所属站点主机映射（如 i.pximg.net → www.pixiv.net）
 * 命中映射的图片走服务端代理：注入"看图人"该站点凭据与站点 Referer，解决前端裂图。
     */
    private Map<String, String> credentialImageHosts = new HashMap<>(Map.of("i.pximg.net", "www.pixiv.net"));

    /**
     * 脚本开发流水线最大轮次（§9.5 MAX_ROUNDS）
     */
    private int devMaxRounds = 3;

    /**
     * 单用户每日开发任务配额
     */
    private int devDailyQuotaPerUser = 10;

    /**
     * 单任务总超时（分钟）
     */
    private long devTimeoutMinutes = 5;

    /**
     * 启动时回收僵尸任务：单机部署下，应用重启后上一进程遗留的 QUEUED/RUNNING 任务
     * 已无执行者，启动即标记失败，避免永久占用用户的"进行中任务"配额
     */
    private boolean reapStaleTasksOnStartup = true;

    /**
     * 单任务 fetch 次数上限（防 token / 网络失控）
     */
    private int devFetchLimitPerTask = 60;

    /**
     * 单任务 token 上限
     */
    private long devTokenLimitPerTask = 200_000L;

    /**
     * 脚本最大长度（静态扫描长度上限，防超长脚本拖垮解析）
     */
    private int devMaxScriptLength = 100_000;

    /**
     * 质量校验最低分（低于该分判定低质，触发修订）
     */
    private int devQualityMinScore = 60;

    /**
     * 沙箱实测的双关键词（须能产出不同结果，用于反硬编码校验）；
     * 仅作为脚本未声明 testKeywords 时的兜底池，按顺序取用
     */
    private List<String> devTestKeywords = new ArrayList<>(List.of(
            "girl", "landscape", "cosplay", "anime", "wallpaper", "nature"));

    /**
     * 单任务工具调用轮次上限：模型抓取失败时可能反复重试，限制轮次避免无限循环与 token 失控
     */
    private int devMaxToolRounds = 30;

    /**
     * 单次脚本执行的最大出网请求数（防脚本批量请求压垮源站）
     */
    private int egressMaxRequestsPerExecution = 20;

    /**
     * 每主机每秒最大请求数（令牌桶限速，0 或负数表示不限速）
     */
    private double egressMaxPerHostPerSecond = 2.0;

    /**
     * 出网响应缓存 TTL（秒），0 表示不缓存
     */
    private int egressCacheTtlSeconds = 300;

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
                "www.pixiv.net", "i.pximg.net",
                // AGE 番剧详情、播放页与播放器 iframe
                "agedm.io", "www.agedm.io", "jx.wuzhoupai.com",
                // GiriGiriLove 番剧播放资源
                "m3u8.girigirilove.com", "jpg.girigirilove.com",
                "ana.girigirilove.com", "ani.girigirilove.com");
    }
}
