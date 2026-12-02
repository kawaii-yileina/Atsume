package com.elaina.search.config.script;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 脚本沙箱的部署与用户配置（atsume.script.*）。
 *
 * 这里只保留入口路径、外部脚本目录、出站代理和功能开关；
 * 脚本域名白名单以此为最终来源，默认值见 {@link ScriptLimits}；
 * 执行限制和生成预算同样见 {@link ScriptLimits}。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.script")
public class ScriptProperties {

    /**
     * 脚本引擎总开关（关闭后脚本数据源整体下线，回退纯 Java 数据源）。
     */
    private boolean enabled = true;

    /**
     * 外部脚本目录（绝对路径）；默认空 = 仅加载内置脚本，热加载面关闭。
     */
    private String externalDir = "";

    /**
     * 外部技能目录（标准 SKILL.md 所在目录，可多个）；默认空 = 仅加载 classpath 内置技能。
     */
    private List<String> skillDirs = new ArrayList<>();

    /**
     * 脚本内 HTTP 请求的域名白名单（SSRF 防护；不在名单内的域名直接拒绝）。
     */
    private List<String> allowedHosts = new ArrayList<>(ScriptLimits.DEFAULT_ALLOWED_HOSTS);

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
     * 手动代理端口（proxyMode=manual 且 proxyHost 非空时生效，如 Clash 7890）。
     */
    private int proxyPort = 0;

    /**
     * 凭据加密密钥（Base64 编码的 16/24/32 字节 AES 密钥）；空 = 凭据功能关闭。
     * 生产环境务必走环境变量注入，禁止明文入库。
     */
    @lombok.ToString.Exclude
    private String credentialKey = "";

    /**
     * 本地凭据密钥文件路径；credentialKey 为空时从中读取，不存在则自动生成。
     */
    @lombok.ToString.Exclude
    private String credentialKeyFile = "";

    /**
     * 图片代理总开关（为 i.pximg.net 等校验 Referer/Cookie 的源注入看图人凭据）。
     */
    private boolean imageProxyEnabled = true;

    /**
     * 视频流代理总开关：让播放地址与页面同源，满足 Anime4K WebGPU 的纹理读取要求，
     * 同时支持 Range 和 m3u8 分片改写。
     */
    private boolean mediaProxyEnabled = true;

    /**
     * 启动时回收僵尸任务：应用重启后上一进程遗留的 QUEUED/RUNNING 任务
     * 已无执行者，启动即标记失败，避免永久占用用户的“进行中任务”配额。
     */
    private boolean reapStaleTasksOnStartup = true;
}
