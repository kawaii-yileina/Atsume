package com.elaina.search.script;

import java.util.List;

import lombok.Data;

/**
 * 脚本元数据：约定从脚本头部的注释块解析
 * <p>脚本文件第一段须为：</p>
 * <pre>
 * /* nexus-script
 * {"name":"danbooru","searchType":"picture","displayName":"Danbooru 插画",
 *  "description":"...","requiresAuth":false}
 * *&#47;
 * </pre>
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
     * 统一筛选维度声明（§9.7）：脚本声明支持哪些统一筛选维度，流水线强制验证其真实生效
     */
    private List<String> filters;

    /**
     * 站点适配的实测关键词（2 个以上、该站点真实能搜出结果）：流水线优先用它做沙箱双关键词校验，
     * 避免"固定关键词在某些站点搜不出内容"导致误判
     */
    private List<String> testKeywords;
}

