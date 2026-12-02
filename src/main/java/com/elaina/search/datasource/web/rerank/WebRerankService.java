package com.elaina.search.datasource.web.rerank;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.trace.LlmCallContext;
import com.elaina.search.ai.trace.LlmCallScope;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.search.RerankProperties;
import com.elaina.search.config.search.limits.RerankLimits;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.web.WebResult;
import com.elaina.search.datasource.web.WebSearchDataSource;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.WebRerankRequest;
import com.elaina.search.model.vo.rerank.WebRerankItemVO;
import com.elaina.search.model.vo.rerank.WebRerankVO;
import com.elaina.search.utils.http.ResponseLimits;
import com.elaina.search.utils.http.egress.EgressRequest;
import com.elaina.search.utils.http.egress.EgressResponse;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;
import com.elaina.search.utils.http.policy.UrlMessages;
import com.elaina.search.utils.http.policy.UrlPolicy;
import com.elaina.search.utils.http.policy.UrlSafety;
import com.elaina.search.utils.text.HtmlTextExtractor;
import com.elaina.search.utils.text.JsonUtils;
import com.elaina.search.utils.text.PromptSafety;
import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 网页 AI 排序：收集候选、按需抓取正文，再交给本地 LLM 打分排序。
 * 模型通过 reranker 角色解析，失败时明确报错，不做假排序。
 *
 * @author elaina
 */
@Service
@Slf4j
public class WebRerankService {

    private static final String LEVEL_META = "META";

    private static final String LEVEL_CONTENT = "CONTENT";

    /**
     * 正文抓取策略：任意公网 http/https 地址，禁止内网和保留地址。
     */
    private static final UrlPolicy CONTENT_POLICY =
            UrlPolicy.builder(UrlMessages.of("页面地址")).build();

    private static final String RERANK_SYSTEM = """
            你是搜索结果排序器。请根据用户查询判断每个网页候选的展示价值。
            只返回 JSON，格式为：
            {"scores":[{"index":0,"relevance":0-100,"adRisk":0-100,"intentMatch":0-100,"pageQuality":0-100,"reason":"简短理由"}]}
            不要省略任何候选；无法判断时也必须返回该候选并给出保守分值。
            """;

    private final WebSearchDataSource webSearchDataSource;

    private final LlmProviderRegistry llmProviderRegistry;

    private final RerankProperties properties;

    private final EgressTransport transport;

    /**
     * 正文抓取同样走固定 DNS 的出网层，避免候选页面用 DNS 重绑定指到内网。
     */
    public WebRerankService(WebSearchDataSource webSearchDataSource,
                            LlmProviderRegistry llmProviderRegistry,
                            RerankProperties properties,
                            ScriptProperties scriptProperties) {
        this.webSearchDataSource = webSearchDataSource;
        this.llmProviderRegistry = llmProviderRegistry;
        this.properties = properties;
        this.transport = OkHttpEgressTransport.forRequests(
                Math.max(1000L, RerankLimits.CONTENT_TIMEOUT_MILLIS),
                scriptProperties.getProxyMode(),
                scriptProperties.getProxyHost(),
                scriptProperties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    public WebRerankVO rerank(WebRerankRequest request) {
        ThrowUtils.throwIf(!properties.isEnabled(), ErrorCode.OPERATION_ERROR, "AI 排序未启用");
        String searchText = request.getSearchText() == null ? "" : request.getSearchText().trim();
        ThrowUtils.throwIf(searchText.isBlank(), ErrorCode.PARAMS_ERROR, "排序查询词不能为空");
        String level = normalizeLevel(request.getLevel());
        SearchContext context = SearchContext.empty();
        List<WebResult> candidates = webSearchDataSource.collectRerankCandidates(
                searchText, Math.max(1, request.getCurrent()), context);
        if (candidates == null || candidates.isEmpty()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "未获取到可排序的网页结果");
        }

        int contentFetched = 0;
        List<String> contents = new ArrayList<>();
        // 只有 content 级别才抓候选正文；抓取是附加信息，设 8 秒总预算，超时就用已有内容继续排序。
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

        LlmProvider provider = llmProviderRegistry.get(LlmRole.RERANKER);
        ThrowUtils.throwIf(provider == null || !provider.available(), ErrorCode.OPERATION_ERROR,
                "AI 排序模型未配置，请先在“模型配置”里启用 reranker 角色");
        String raw;
        try (LlmCallScope.Handle ignored =
                     LlmCallScope.open(LlmCallContext.search())) {
            raw = provider.complete(RERANK_SYSTEM, buildPrompt(searchText, level, candidates, contents));
        } catch (RuntimeException e) {
            log.warn("rerank model call failed, reason={}", e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 排序失败，请稍后重试");
        }

        JsonNode scores = parseScores(raw);
        // 模型可能只返回部分候选的分数，这里按 index 对齐；缺失的候选不进入结果，
        // 由返回值的 partial 标记告诉前端“不是所有候选都被评估过”。
        Map<Integer, JsonNode> byIndex = new HashMap<>();
        for (JsonNode score : scores) {
            int index = score.path("index").asInt(-1);
            if (index >= 0 && index < candidates.size()) {
                byIndex.putIfAbsent(index, score);
            }
        }
        if (byIndex.isEmpty()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 排序未返回有效结果");
        }

        List<ScoredCandidate> scored = new ArrayList<>();
        for (Map.Entry<Integer, JsonNode> entry : byIndex.entrySet()) {
            JsonNode score = entry.getValue();
            int relevance = clamp(score.path("relevance").asInt(0));
            int adRisk = clamp(score.path("adRisk").asInt(0));
            int intent = clamp(score.path("intentMatch").asInt(0));
            int quality = clamp(score.path("pageQuality").asInt(0));
            // 加权时把广告风险作为减分项：相关性/意图/质量再高，广告页也要压到后面。
            int total = clamp((int) Math.round(relevance * 0.55 + intent * 0.25
                    + quality * 0.2 - adRisk * 0.35));
            scored.add(new ScoredCandidate(entry.getKey(), relevance, adRisk, intent, quality, total,
                    score.path("reason").asText("")));
        }
        scored.sort(Comparator.comparingInt(ScoredCandidate::score).reversed()
                .thenComparingInt(ScoredCandidate::index));

        int topN = Math.min(Math.max(1, RerankLimits.TOP_N), scored.size());
        List<WebRerankItemVO> items = new ArrayList<>(topN);
        for (ScoredCandidate candidate : scored.subList(0, topN)) {
            WebResult item = candidates.get(candidate.index());
            items.add(new WebRerankItemVO(item.title(), item.snippet(), item.url(), item.source(),
                    candidate.relevance(), candidate.adRisk(), candidate.intentMatch(),
                    candidate.pageQuality(), candidate.score(), candidate.reason(),
                    riskLabel(candidate.relevance(), candidate.adRisk(), candidate.pageQuality())));
        }
        return new WebRerankVO(items, byIndex.size() < candidates.size(),
                candidates.size(), contentFetched, provider.modelName(), List.of());
    }

    private String buildPrompt(String searchText, String level, List<WebResult> candidates,
                               List<String> contents) {
        StringBuilder builder = new StringBuilder();
        builder.append("查询：").append(searchText).append('\n');
        builder.append("级别：").append(level).append('\n');
        builder.append("候选：\n");
        for (int i = 0; i < candidates.size(); i++) {
            WebResult item = candidates.get(i);
            StringBuilder detail = new StringBuilder();
            detail.append("标题：").append(item.title()).append('\n');
            detail.append("摘要：").append(item.snippet()).append('\n');
            detail.append("URL：").append(item.url());
            String content = contents.get(i);
            if (content != null && !content.isBlank()) {
                detail.append("\n正文：").append(content);
            }
            builder.append('[').append(i).append("] 来源：").append(item.source()).append('\n');
            builder.append(PromptSafety.wrapUntrusted("candidate_" + i, detail.toString())).append('\n');
        }
        return builder.toString();
    }

    /**
     * 从模型输出中截取第一个完整 JSON 对象，容忍前后包裹的说明文字或代码块。
     */
    private JsonNode parseScores(String raw) {
        if (raw == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 排序未返回内容");
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 排序返回格式不正确");
        }
        try {
            JsonNode scores = JsonUtils.readTree(raw.substring(start, end + 1)).path("scores");
            return scores.isArray() ? scores : JsonUtils.readTree("[]");
        } catch (RuntimeException e) {
            log.warn("rerank output parse failed, reason={}", e.getMessage());
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "AI 排序返回格式不正确");
        }
    }

    private String normalizeLevel(String level) {
        String value = level == null || level.isBlank() ? LEVEL_META : level.trim().toUpperCase();
        ThrowUtils.throwIf(!LEVEL_META.equals(value) && !LEVEL_CONTENT.equals(value),
                ErrorCode.PARAMS_ERROR, "排序级别只能是 META 或 CONTENT");
        return value;
    }

    private String fetchContent(String url) {
        try {
            URI uri = UrlSafety.require(url, CONTENT_POLICY);
            EgressRequest request = new EgressRequest("GET", uri,
                    Map.of("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"), null);
            try (EgressResponse response = transport.send(request)) {
                if (response.status() != 200) {
                    return null;
                }
                String body = ResponseLimits.readText(response.body(),
                        RerankLimits.CONTENT_MAX_BYTES, response.header("content-type"));
                return HtmlTextExtractor.toPlainText(body, RerankLimits.CONTENT_MAX_CHARS);
            }
        } catch (Exception e) {
            log.debug("rerank content fetch failed, url={}", url);
            return null;
        }
    }

    private int clamp(int value) {
        return Math.max(0, Math.min(100, value));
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

    /**
     * 单个候选的模型打分结果。
     */
    private record ScoredCandidate(int index, int relevance, int adRisk, int intentMatch,
                                   int pageQuality, int score, String reason) {
    }
}
