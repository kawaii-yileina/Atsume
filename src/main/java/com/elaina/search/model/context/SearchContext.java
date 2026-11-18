package com.elaina.search.model.context;

import com.elaina.search.model.captcha.CaptchaChallengeCollector;

/**
 * 搜索上下文，传递当前用户、管理员标记和验证码挑战收集器。
 *
 * @param userId     当前登录用户 id，匿名时为 null
 * @param admin      是否为管理员
 * @param challenges 验证码挑战收集器，可为 null
 * @author elaina
 */
public record SearchContext(Long userId, boolean admin, CaptchaChallengeCollector challenges) {

    public SearchContext(Long userId, boolean admin) {
        this(userId, admin, null);
    }

    private static final SearchContext ANONYMOUS = new SearchContext(null, false, null);

    public static SearchContext anonymous() {
        return ANONYMOUS;
    }

    public static SearchContext of(Long userId) {
        return userId == null ? ANONYMOUS : new SearchContext(userId, false, null);
    }

    public static SearchContext of(Long userId, boolean admin) {
        return new SearchContext(userId, admin, null);
    }

    public static SearchContext withChallenges(Long userId, boolean admin,
                                               CaptchaChallengeCollector challenges) {
        return new SearchContext(userId, admin, challenges);
    }

    public boolean isAnonymous() {
        return userId == null;
    }
}
