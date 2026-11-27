package com.elaina.search.script.model;
import com.elaina.search.model.enums.SearchTypeEnum;

import java.util.List;

import lombok.Data;

/**
 * 脚本元数据：约定从脚本头部的注释块解析
 * 脚本文件第一段须为：
 *
 * /* atsume-script
 * {"name":"danbooru","searchType":"picture","displayName":"Danbooru 插画",
 *  "description":"...","requiresAuth":false}
 * *&#47;
 *
 *
 * @author elaina
 */
@Data
public class ScriptMeta {

    /**
     * 脚本唯一标识（与文件名一致），用于注册表寻址与失败计数
     */
    private String name;

    /**
     * 提供的数据类型，必须是 SearchTypeEnum 之一（如 picture）
     */
    private String searchType;

    /**
     * 展示名（管理端/AI 能力清单用）
     */
    private String displayName;

    /**
     * 一句话能力描述（AI listSources 用）
     */
    private String description;

    /**
     * 是否需要用户登录凭据（如 pixiv Cookie）；为 true 时 AI 应引导用户提供，拒绝则换源
     */
    private boolean requiresAuth;

    /**
     * 出网域名白名单声明（§9.3 L2：与全局策略取交集；为空表示仅用全局白名单）
     */
    private List<String> allowedHosts;

    /**
     * 需要服务端图片代理的图片主机映射，如 ["i.pximg.net=www.pixiv.net"]。
     * 等号右侧是需要注入 Referer/Cookie 的站点主机；不写右侧时按图片主机自身处理。
     * 精确到主机级的细粒度配置；未声明时若 imageProxy=true 仍会代理。
     */
    private List<String> imageProxyHosts;

    /**
     * 脚本级图片代理开关：true 时该脚本返回的全部图片走服务端代理，
     * Referer/Cookie 注入到结果条目来源页主机；imageProxyHosts 为按主机的细粒度补充
     */
    private Boolean imageProxy;

    /**
     * 统一筛选维度（§9.7）：脚本声明支持哪些统一筛选维度，流水线强制验证，不实现无效
     */
    private List<String> filters;

    /**
     * 验证页的忽略选择器：命中这些元素的页面不当作人机验证页。
     *
     * 典型场景是站点登录弹窗里带验证码输入框（如 AGE 的 #loginForm），
     * 整页仍是正常内容页。脚本作者在 meta 里声明即可，不需要改 Java 判定逻辑。
     */
    private List<String> challengeIgnoreSelectors;

    /**
     * 验证页的忽略文案：页面正文包含这些片段时不触发文字型验证页判定。
     */
    private List<String> challengeIgnoreText;

    /**
     * 站点适配的实测关键词（2 个以上、该站点真实能搜出结果）：流水线优先用它做沙箱双关键词校验，
     * 避免"固定关键词在某些站点搜不出内容"导致误判
     */
    private List<String> testKeywords;
}

