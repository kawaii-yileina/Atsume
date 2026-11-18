package com.elaina.search.model.captcha;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;

/**
 * 单次搜索的验证码挑战收集器，可由脚本线程写入、由请求线程读取。
 *
 * @author elaina
 */
public class CaptchaChallengeCollector {

    private final List<CaptchaChallengeVO> challenges = new CopyOnWriteArrayList<>();

    public void add(CaptchaChallengeVO challenge) {
        if (challenge == null) {
            return;
        }
        boolean duplicated = challenges.stream().anyMatch(existing ->
                Objects.equals(existing.source(), challenge.source())
                        && Objects.equals(existing.url(), challenge.url()));
        if (!duplicated) {
            challenges.add(challenge);
        }
    }

    public List<CaptchaChallengeVO> snapshot() {
        return List.copyOf(challenges);
    }
}
