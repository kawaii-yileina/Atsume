package com.elaina.search.model.vo.user;

/**
 * GitHub 用户信息（OAuth 换取后的一次性载体，用后即弃）
 *
 * @param openid    GitHub 用户唯一 id
 * @param loginName GitHub 登录名
 * @param avatarUrl 头像
 * @param bio       简介
 * @author elaina
 */
public record GitHubUserInfo(String openid, String loginName, String avatarUrl, String bio) {
}
