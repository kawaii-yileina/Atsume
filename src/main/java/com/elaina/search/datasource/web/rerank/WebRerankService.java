package com.elaina.search.datasource.web.rerank;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.elaina.search.ai.proxy.AiPyClient;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.RerankProperties;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.datasource.web.WebSearchDataSource;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.WebRerankRequest;
import com.elaina.search.model.vo.rerank.WebRerankItemVO;
import com.elaina.search.model.vo.rerank.WebRerankVO;
import com.elaina.search.utils.http.SsrfUtils;
import com.elaina.search.utils.text.HtmlTextExtractor;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

/**
 * 网页 AI 重排：收集多引擎候选，按 META/CONTENT 级别调用 Python reranker。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WebRerankService {

    private static final String LEVEL_META = "META";

    private static final String LEVEL_CONTENT = "CONTENT";

    private final WebSearchDataSource webSearchDataSource;

    private final AiPyClient aiPyClient;

    private final RerankProperties properties;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public WebRerankVO rerank(WebRerankRequest request, Long userId, boolean admin) {
        ThrowUtils.throwIf(!properties.isEnabled(), ErrorCode.OPERATION_ERROR, "AI 重排未启用");
        String searchText = request.getSearchText() == null ? "" : request.getSearchText().trim();
        ThrowUtils.throwIf(searchText.isBlank(), ErrorCode.PARAMS_ERROR, "重排查询词不能为空");
        String level = normalizeLevel(request.getLevel());
        SearchContext context = userId == null ? SearchContext.anonymous() : SearchContext.of(userId, admin);
        List<WebResult> candidates = webSearchDataSource.collectRerankCandidates(
                searchText, Math.max(1, request.getCurrent()), context);
        if (candidates == null || candidates.isEmpty()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "未获取到可重排的网页结果");
        }

        int contentFetched = 0;
        List<String> contents = new ArrayList<>();
        if (LEVEL_CONTENT.equals(level)) {
            List<CompletableFuture<String>> tasks = new ArrayList<>();
            for (WebResult candidate : candidates) {
                tasks.add(CompletableFuture.supplyAsync(() -> fetchContent(candidate.url())));
            }
            try {
                CompletableFuture.allOf(tasks.toArray(new CompletableFuture[0]))
                        .get(8, TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException e) {
                tasks.forEach(task -> task.cancel(true));
                log.warn("rerank content budget exhausted, tasks={}", tasks.size());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException e) {
                log.warn("rerank content partial failure, reason={}",
                        e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            }
            for (CompletableFuture<String> task : tasks) {
                String content = task.isDone() && !task.isCompletedExceptionally()
                        ? task.getNow("") : "";
                contents.add(content);
                if (content != null && !content.isBlank()) {
                    contentFetched++;
                }
            }
        } else {
            for (int i = 0; i < candidates.size(); i++) {
                contents.add("");
            }
        }

        List<Map<String, Object>> payloadCandidates = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            WebResult item = candidates.get(i);
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("index", i);
            payload.put("title", item.title());
            payload.put("snippet", item.snippet());
            payload.put("url", item.url());
            payload.put("source", item.source());
            if (LEVEL_CONTENT.equals(level)) {
                payload.put("content", contents.get(i));
            }
            payloadCandidates.add(payload);
        }
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("searchText", searchText);
        body.put("level", level);
        body.put("candidates", payloadCandidates);

        ResponseEntity<String> response = aiPyClient.exchange(HttpMethod.POST, "/api/ai-py/rerank",
                JsonUtils.toJson(body), userId, admin);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            log.warn("python rerank failed, status={}, body={}", response.getStatusCode(),
                    response.getBody() == null ? "" : response.getBody());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 重排服务不可用");
        }
        JsonNode data = JsonUtils.readTree(response.getBody()).path("data");
        JsonNode scores = data.path("scores");
        if (!scores.isArray() || scores.isEmpty()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 重排未返回有效结果");
        }
        Map<Integer, JsonNode> byIndex = new HashMap<>();
        for (JsonNode score : scores) {
            int index = score.path("index").asInt(-1);
            if (index >= 0 && index < candidates.size()) {
                byIndex.putIfAbsent(index, score);
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator
                .comparingInt((Integer index) -> byIndex.getOrDefault(index,
                        JsonUtils.readTree("{}")).path("score").asInt(0))
                .reversed()
                .thenComparingInt(index -> index));
        int topN = Math.min(Math.max(1, properties.getTopN()), order.size());
        List<WebRerankItemVO> items = new ArrayList<>(topN);
        for (Integer index : order.subList(0, topN)) {
            WebResult item = candidates.get(index);
            JsonNode score = byIndex.getOrDefault(index, JsonUtils.readTree("{}"));
            int relevance = score.path("relevance").asInt(0);
            int adRisk = score.path("adRisk").asInt(0);
            int intent = score.path("intentMatch").asInt(0);
            int quality = score.path("pageQuality").asInt(0);
            int total = score.path("score").asInt(0);
            items.add(new WebRerankItemVO(item.title(), item.snippet(), item.url(), item.source(),
                    relevance, adRisk, intent, quality, total,
                    score.path("reason").asText(""), riskLabel(relevance, adRisk, quality)));
        }
        return new WebRerankVO(items, data.path("degraded").asBoolean(false),
                candidates.size(), contentFetched, data.path("model").asText(""), List.of());
    }

    private String normalizeLevel(String level) {
        String value = level == null || level.isBlank() ? LEVEL_META : level.trim().toUpperCase();
        ThrowUtils.throwIf(!LEVEL_META.equals(value) && !LEVEL_CONTENT.equals(value),
                ErrorCode.PARAMS_ERROR, "重排级别只能是 META 或 CONTENT");
        return value;
    }

    private String fetchContent(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || !SsrfUtils.isPublicAddress(uri.getHost())) {
                return null;
            }
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(Math.max(1000, properties.getContentTimeoutMillis())))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            return HtmlTextExtractor.toPlainText(response.body(), properties.getContentMaxChars());
        } catch (Exception e) {
            log.debug("rerank content fetch failed, url={}", url);
            return null;
        }
    }

    private String riskLabel(int relevance, int adRisk, int quality) {
        if (adRisk >= 60) {
            return "AD";
        }
        if (quality >= 70) {
            return "LOW_QUALITY";
        }
        if (relevance < 40) {
            return "LOW_RELEVANCE";
        }
        return "";
    }
}

