package com.elaina.search.model.context;

import com.elaina.search.model.captcha.CaptchaChallengeCollector;

/**
 * 一次检索或脚本执行的运行上下文。
 *
 * 桌面版只有一个本机使用者，上下文不再携带用户 ID 或管理员标记，
 * 只保留执行过程中需要回传的人机验证挑战收集器。
 *
 * @param challenges 验证挑战收集器，可为 null
 * @author elaina
 */
public record SearchContext(CaptchaChallengeCollector challenges) {

    private static final SearchContext EMPTY = new SearchContext(null);

    public static SearchContext empty() {
        return EMPTY;
    }

    public static SearchContext withChallenges(CaptchaChallengeCollector challenges) {
        return new SearchContext(challenges);
    }
}
