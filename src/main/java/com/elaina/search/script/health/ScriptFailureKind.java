package com.elaina.search.script.health;

/**
 * 失败类型：面向用户的粗分类，不追求把每一种异常都单独命名。
 * 新增类型时必须同步客户端文案，避免界面出现英文枚举值。
 *
 * @author elaina
 */
public enum ScriptFailureKind {
    /** 网络、DNS、连接、TLS、代理不可用 */
    NETWORK,
    /** 目标站点返回 4xx/5xx */
    SITE,
    /** 请求过于频繁或被限流 */
    RATE_LIMIT,
    /** 需要登录、Cookie 失效或人机验证 */
    AUTH,
    /** 页面结构变化、返回结构非法、没解析到播放地址 */
    PARSE,
    /** 脚本自身异常：超时、死循环、缺函数、编译失败 */
    SCRIPT,
    /** 无法归类，保留原始错误摘要 */
    UNKNOWN
}
