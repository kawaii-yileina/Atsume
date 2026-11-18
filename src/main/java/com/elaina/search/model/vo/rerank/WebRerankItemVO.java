package com.elaina.search.model.vo.rerank;

/**
 * AI 重排后的网页条目。
 *
 * @author elaina
 */
public record WebRerankItemVO(String title, String snippet, String url, String source,
                              int relevance, int adRisk, int intentMatch, int pageQuality,
                              int score, String reason, String risk) {
}
