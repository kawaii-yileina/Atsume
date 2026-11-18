package com.elaina.search.model.vo.rerank;

import java.util.List;

import com.elaina.search.model.vo.captcha.CaptchaChallengeVO;

/**
 * 网页 AI 重排结果。
 *
 * @author elaina
 */
public record WebRerankVO(List<WebRerankItemVO> items, boolean degraded,
                          int candidateCount, int contentFetched, String model,
                          List<CaptchaChallengeVO> challenges) {
}
