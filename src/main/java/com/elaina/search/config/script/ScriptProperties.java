package com.elaina.search.config.script;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本沙箱配置（atsume.script.*）
 * 数据源插件脚本（GraalJS）的执行与安全约束全部集中于此。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.script")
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
     * 出站代理模式：`system` 跟随系统代理，`direct` 强制直连，`manual` 使用
     * proxyHost/proxyPort。默认跟随系统，用户可在桌面设置里切换。
     */
    private String proxyMode = "system";

    /**
     * 手动代理地址（proxyMode=manual 时生效）；空时退回跟随系统代理。
     */
    private String proxyHost = "";

    /**
     * 手动代理端口（proxyMode=manual 且 proxyHost 非空时生效，如 Clash 7890）
     */
    private int proxyPort = 0;

    /**
     * 直连域名：即使配置了出站代理，这些域名也绕过代理。
     *
     * agedm.io 的浏览器回退会被代理节点返回 502；塔读和漫客栈是国内站点，
     * 直连比走境外代理稳定；非凡资源的采集接口需要代理，但它的 m3u8 CDN
     * 对代理节点返回 403，播放域名必须直连。三类来源按域名分别处理。
     */
    private List<String> proxyBypassHosts = new ArrayList<>(List.of(
            "agedm.io", "www.agedm.io",
            "tadu.com", "mkzhan.com", "mkzcdn.com",
            "ffzy-online.com", "ffzy-online1.com", "ffzy-online2.com",
            "ffzy-online3.com", "ffzy-online5.com", "ffzy-online6.com",
            "ffzy-play.com", "ffzy-play2.com", "ffzy-play5.com",
            "ffzy-play6.com", "ffzy-play9.com",
            "ffzy-plays.com", "ffzy-plays50.com", "ffzy-bofang.com",
            "ffzyread2.com", "feifei-play.com", "feifei-kan.com",
            // B 站接口和弹幕 XML 直连可用，走本机代理会 TLS 握手失败。
            "api.bilibili.com", "comment.bilibili.com", "www.bilibili.com",
            "i0.hdslb.com", "i1.hdslb.com", "i2.hdslb.com", "s1.hdslb.com"));

    /**
     * 凭据加密密钥（Base64 编码的 16/24/32 字节 AES 密钥）；空 = 凭据功能关闭
 * 生产环境务必走环境变量注入，禁止明文入库。
     */
    @lombok.ToString.Exclude
    private String credentialKey = "";

    /**
     * 本地凭据密钥文件路径；credentialKey 为空时从中读取，不存在则自动生成。
     * 桌面版用它保存 API Key 和用户 Cookie，避免第一次使用还需要手工配置环境变量。
     */
    @lombok.ToString.Exclude
    private String credentialKeyFile = "";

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
     * 视频流代理总开关：让播放地址与页面同源，满足 Anime4K WebGPU 的纹理读取要求，
     * 同时支持 Range 和 m3u8 分片改写。
     */
    private boolean mediaProxyEnabled = true;

    /**
     * 视频代理地址前缀（默认 /api，和图片代理保持一致）
     */
    private String mediaProxyUrlPrefix = "/api";

    /**
     * m3u8 播放列表最大读取字节数，防止异常源返回超大文本
     */
    private int mediaPlaylistMaxBytes = 2 * 1024 * 1024;

    /**
     * 需凭据注入的图片主机 → 凭据所属站点主机映射（如 i.pximg.net → www.pixiv.net）
 * 命中映射的图片走服务端代理：注入"看图人"该站点凭据与站点 Referer，解决前端裂图。
     */
    private Map<String, String> credentialImageHosts = new HashMap<>(Map.of("i.pximg.net", "www.pixiv.net"));

    /**
     * 脚本开发流水线最大轮次（§9.5 MAX_ROUNDS）。
     *
     * 首轮整篇生成，之后按失败反馈做差分修复并跑完整验证，轮次越多成本越高；
     * 正常站点首轮或一次定向修复即可完成，三轮留出“首轮生成 → 失败反馈修复 → 再修一次”的余量。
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
     * 单任务 token 上限：按供应商返回的真实用量累计，超过后任务失败并停止后续模型调用。
     * 小于等于 0 表示不限制。
     */
    private long devTokenLimitPerTask = 600_000L;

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
     * 返回给模型的技能文档长度上限。
     *
     * 契约文档约 12600 字符，上限低于这个值会让模型只看到半篇，进而猜错脚本 API。
     */
    private int devSkillTextLimit = 16000;

    /**
     * 探查阶段允许的工具轮次上限：探查只观察站点结构，轮次用尽后关闭工具直接输出结论。
     * 一轮可以同时发出多个抓取请求，4 轮通常足够覆盖根页面、列表页、详情页和一个接口。
     */
    private int devProbeMaxToolRounds = 4;

    /**
     * 探查阶段抓取次数上限（fetchPage、fetchJson、postJson 合计）。
     *
     * 探查是模型的"眼睛"，但站点持续 403/503 时模型会反复换地址尝试；
     * 上限防止把全部轮次耗在抓页面上、最终没有结论。
     */
    private int devExploreMaxCalls = 8;

    /**
     * 站点画像正文最大字符数；超出时按字段限长，避免画像重新膨胀成生成阶段的负担。
     */
    private int devSiteProfileMaxChars = 2_000;

    /**
     * 摘要调用接收的探查记录最大字符数，防止把整个探查过程原样塞进摘要请求。
     */
    private int devSiteProfileInputChars = 8_000;

    /**
     * 探查阶段上下文 token 上限（按字符比例估算）；超过后先裁剪较早工具结果，再丢弃最旧轮次。
     * 小于等于 0 表示不按 token 压缩。
     */
    private int devContextMaxTokens = 60_000;

    /**
     * 探查阶段最多保留的完整对话轮数；小于等于 0 表示不按轮数限制。
     */
    private int devContextMaxTurns = 0;

    /**
     * 压缩上下文时最近多少个工具结果保持原样，更早的才允许裁剪。
     */
    private int devRetainRecentToolResults = 2;

    /**
     * 修复轮是否让模型提交内联编辑，而不是重写整篇脚本。
     *
     * 脚本约 5–7KB，整篇重写会重复输出两千 token，还容易把已通过的函数改坏；
     * 编辑块应用失败时会自动回退到整篇重写，关闭本项等于始终整篇重写。
     */
    private boolean devDiffEditEnabled = true;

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
     * 内置白名单：三类插画源及其 CDN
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
