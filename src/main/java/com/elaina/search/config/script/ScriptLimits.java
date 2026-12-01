package com.elaina.search.config.script;

import java.util.List;
import java.util.Map;

/**
 * 脚本沙箱与脚本工坊的内部固定参数。
 *
 * 执行限制、出网名额、代理绕过站点和 AI 生成预算都属于实现约束，
 * 调整会影响安全边界或成本，不对外开放修改；
 * 部署路径、代理和开关仍由 {@link ScriptProperties} 管理。
 *
 * @author elaina
 */
public final class ScriptLimits {

    /**
     * 单次脚本执行的语句数上限（防死循环/资源耗尽）。
     */
    public static final long STATEMENT_LIMIT = 2_000_000L;

    /**
     * 单次脚本执行超时（毫秒），超时强制中断脚本线程。
     */
    public static final long TIMEOUT_MILLIS = 10_000L;

    /**
     * 单次 HTTP 响应体大小上限（字节）。
     */
    public static final int MAX_BODY_SIZE = 5 * 1024 * 1024;

    /**
     * 脚本 HTTP 连接/读取超时（毫秒）。
     */
    public static final long HTTP_TIMEOUT_MILLIS = 10_000L;

    /**
     * 图片代理单次响应体上限（字节）。
     */
    public static final int IMAGE_PROXY_MAX_BYTES = 8 * 1024 * 1024;

    /**
     * 图片代理地址前缀。
     */
    public static final String IMAGE_PROXY_URL_PREFIX = "/api";

    /**
     * 视频代理地址前缀，和图片代理保持一致。
     */
    public static final String MEDIA_PROXY_URL_PREFIX = "/api";

    /**
     * m3u8 播放列表最大读取字节数，防止异常源返回超大文本。
     */
    public static final int MEDIA_PLAYLIST_MAX_BYTES = 2 * 1024 * 1024;

    /**
     * 单次脚本执行的最大出网请求数（防脚本批量请求压垮源站）。
     */
    public static final int EGRESS_MAX_REQUESTS_PER_EXECUTION = 20;

    /**
     * 每主机每秒最大请求数（令牌桶限速）。
     */
    public static final double EGRESS_MAX_PER_HOST_PER_SECOND = 2.0;

    /**
     * 直连域名：即使配置了出站代理，这些域名也绕过代理。
     *
     * agedm.io 的浏览器回退会被代理节点返回 502；塔读和漫客栈是国内站点，
     * 直连比走境外代理稳定；非凡资源的采集接口需要代理，但它的 m3u8 CDN
     * 对代理节点返回 403，播放域名必须直连。三类来源按域名分别处理。
     */
    public static final List<String> PROXY_BYPASS_HOSTS = List.of(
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
            "i0.hdslb.com", "i1.hdslb.com", "i2.hdslb.com", "s1.hdslb.com");

    /**
     * 需凭据注入的图片主机 → 凭据所属站点主机映射。
     *
     * 命中映射的图片走服务端代理：注入“看图人”该站点凭据与站点 Referer，解决前端裂图。
     */
    public static final Map<String, String> CREDENTIAL_IMAGE_HOSTS = Map.of(
            "i.pximg.net", "www.pixiv.net");

    /**
     * 内置白名单：三类插画源及其 CDN。
     */
    public static final List<String> DEFAULT_ALLOWED_HOSTS = List.of(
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

    /**
     * 脚本开发流水线最大轮次：首轮整篇生成，之后按失败反馈做差分修复。
     */
    public static final int DEV_MAX_ROUNDS = 3;

    /**
     * 单任务 token 上限；小于等于 0 表示不限制。
     */
    public static final long DEV_TOKEN_LIMIT_PER_TASK = 600_000L;

    /**
     * 脚本最大长度（静态扫描长度上限，防超长脚本拖垮解析）。
     */
    public static final int DEV_MAX_SCRIPT_LENGTH = 100_000;

    /**
     * 质量校验最低分（低于该分判定低质，触发修订）。
     */
    public static final int DEV_QUALITY_MIN_SCORE = 60;

    /**
     * 沙箱实测的双关键词兜底池，按顺序取用。
     */
    public static final List<String> DEV_TEST_KEYWORDS = List.of(
            "girl", "landscape", "cosplay", "anime", "wallpaper", "nature");

    /**
     * 返回给模型的技能文档长度上限。
     *
     * 契约文档约 12600 字符，上限低于这个值会让模型只看到半篇，进而猜错脚本 API。
     */
    public static final int DEV_SKILL_TEXT_LIMIT = 16_000;

    /**
     * 探查阶段允许的工具轮次上限。
     */
    public static final int DEV_PROBE_MAX_TOOL_ROUNDS = 4;

    /**
     * 探查阶段抓取次数上限（fetchPage、fetchJson、postJson 合计）。
     */
    public static final int DEV_EXPLORE_MAX_CALLS = 8;

    /**
     * 站点画像正文最大字符数。
     */
    public static final int DEV_SITE_PROFILE_MAX_CHARS = 2_000;

    /**
     * 摘要调用接收的探查记录最大字符数。
     */
    public static final int DEV_SITE_PROFILE_INPUT_CHARS = 8_000;

    /**
     * 探查阶段上下文 token 上限；小于等于 0 表示不按 token 压缩。
     */
    public static final int DEV_CONTEXT_MAX_TOKENS = 60_000;

    /**
     * 探查阶段最多保留的完整对话轮数；小于等于 0 表示不按轮数限制。
     */
    public static final int DEV_CONTEXT_MAX_TURNS = 0;

    /**
     * 压缩上下文时最近多少个工具结果保持原样。
     */
    public static final int DEV_RETAIN_RECENT_TOOL_RESULTS = 2;

    /**
     * 修复轮是否让模型提交内联编辑，而不是重写整篇脚本。
     */
    public static final boolean DEV_DIFF_EDIT_ENABLED = true;

    private ScriptLimits() {
    }
}
