package com.elaina.search.ai.runtime.context.compaction;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.elaina.search.ai.runtime.context.CharRatioTokenEstimator;
import com.elaina.search.ai.runtime.context.ChatMessageTokens;
import com.elaina.search.ai.runtime.context.TokenEstimator;
import com.elaina.search.ai.runtime.usage.ModelUsage;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 摘要式上下文压缩。
 *
 * 超过轮次或 token 上限时，把较早轮次交给 {@link ContextSummarizer} 压成一条背景消息，
 * 最近若干轮原样保留；模型因此记得任务目标、已确认事实和失败原因，不会像直接丢弃旧轮次那样
 * 忘记已经查过什么。
 *
 * 摘要调用失败、模型不可用或摘要后仍超预算时，回退到 {@link TurnWindowContextCompactor}
 * 的硬裁剪，保证上下文体量始终受控。
 *
 * @author elaina
 */
@Slf4j
public final class SummarizingContextCompactor implements ContextCompactor {

    /**
     * 默认保留的最近轮数：太少会让模型丢掉刚做完的操作，太多则压缩效果不明显。
     */
    private static final int DEFAULT_KEEP_RECENT_TURNS = 3;

    /**
     * 摘要输入的上限：只压缩最近这段记录，更早的内容不再作为原始文本传给摘要模型。
     */
    private static final int DEFAULT_MAX_TRANSCRIPT_CHARS = 24_000;

    /**
     * 单轮长工具循环压缩时保留的最近消息数：足够模型看到当前进度，又不会把抓取记录全部保留。
     */
    private static final int DEFAULT_KEEP_TAIL_MESSAGES = 4;

    private static final int MIN_TARGET_TOKENS = 200;

    private static final int MAX_TARGET_TOKENS = 2_000;

    /**
     * 单条消息进入摘要输入前的长度上限，避免一条超大工具结果占满整个摘要请求。
     */
    private static final int MAX_MESSAGE_CHARS = 2_000;

    private static final String SUMMARY_HEADER =
            "以下是对更早对话的压缩检查点，作为已确认背景继续使用；与最近消息冲突时以最近消息为准。\n";

    private static final String EARLIER_OMITTED = "（更早的记录已省略）\n";

    /**
     * 自动保留的关键证据：链接与 HTTP 状态码。选择器和字段名交给摘要模型逐字保留，
     * 这两类内容用正则提取，避免模型漏写后模型还得重新抓页面。
     */
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s\"'<>()\\[\\]{}，。；]+");

    private static final Pattern STATUS_PATTERN = Pattern.compile("HTTP\\s*\\d{3}");

    private static final String EVIDENCE_HEADER = "## 关键证据（自动保留）\n";

    private static final int MAX_EVIDENCE_ITEMS = 16;

    private static final int MAX_EVIDENCE_CHARS = 1_200;

    /**
     * 摘要正文的最小可用长度：证据块占满预算时仍要留出可读的结论。
     */
    private static final int MIN_SUMMARY_CHARS = 200;

    private final ContextSummarizer summarizer;

    private final TokenEstimator estimator;

    private final int keepRecentTurns;

    private final int maxTranscriptChars;

    private final ContextCompactor fallback;

    public SummarizingContextCompactor(ContextSummarizer summarizer, TokenEstimator estimator) {
        this(summarizer, estimator, DEFAULT_KEEP_RECENT_TURNS, DEFAULT_MAX_TRANSCRIPT_CHARS);
    }

    public SummarizingContextCompactor(ContextSummarizer summarizer, TokenEstimator estimator,
                                       int keepRecentTurns, int maxTranscriptChars) {
        this.summarizer = summarizer;
        this.estimator = estimator == null ? new CharRatioTokenEstimator() : estimator;
        this.keepRecentTurns = Math.max(keepRecentTurns, 1);
        this.maxTranscriptChars = Math.max(maxTranscriptChars, MIN_TARGET_TOKENS);
        this.fallback = new TurnWindowContextCompactor(this.estimator);
    }

    @Override
    public CompactedContext compact(CompactionRequest request) {
        List<ChatMessage> messages = request == null ? null : request.messages();
        if (messages == null || messages.isEmpty()) {
            return new CompactedContext(List.of(), false, 0, 0, ModelUsage.EMPTY);
        }
        int beforeTokens = estimate(messages);
        List<ChatMessage> systemMessages = new ArrayList<>();
        int firstTurnIndex = 0;
        while (firstTurnIndex < messages.size() && messages.get(firstTurnIndex) instanceof SystemMessage) {
            systemMessages.add(messages.get(firstTurnIndex));
            firstTurnIndex++;
        }
        if (firstTurnIndex >= messages.size()) {
            return CompactedContext.unchanged(List.copyOf(messages), beforeTokens);
        }

        List<List<ChatMessage>> turns = TurnWindowContextCompactor.groupIntoTurns(
                messages.subList(firstTurnIndex, messages.size()));
        if (!overLimit(beforeTokens, turns.size(), request)) {
            return CompactedContext.unchanged(List.copyOf(messages), beforeTokens);
        }
        if (turns.size() == 1) {
            // 单轮内不断调用工具的探查场景：没有“旧轮次”可压缩，改为压缩这一轮的中间记录
            return compactLongTurn(systemMessages, new ArrayList<>(turns.get(0)), beforeTokens, request);
        }

        int recentCount = recentTurnCount(turns.size(), request.maxTurns());
        if (recentCount <= 0) {
            // 窗口小到摘要放不下：直接裁剪，避免压缩后的轮数仍然超限
            return fallbackTrim(beforeTokens, request, ModelUsage.EMPTY);
        }
        List<List<ChatMessage>> recentTurns = new ArrayList<>(
                turns.subList(turns.size() - recentCount, turns.size()));
        List<List<ChatMessage>> olderTurns = turns.subList(0, turns.size() - recentCount);
        if (summaryCannotHelp(estimateTurns(olderTurns), beforeTokens, request)) {
            // 超预算的部分集中在最近轮次，摘要旧轮次压不下来，直接硬裁剪，避免重复调用摘要模型
            return fallbackTrim(beforeTokens, request, ModelUsage.EMPTY);
        }
        int targetTokens = targetTokens(request.maxApproxTokens());
        String evidence = extractEvidence(olderTurns, targetTokens);
        ContextSummarizer.Summary summary = summarize(olderTurns, targetTokens);

        if (summary.usable()) {
            List<ChatMessage> merged = build(systemMessages, recentTurns, summary, targetTokens,
                    evidence);
            // 摘要后仍超预算时继续丢弃更早的保留轮次，摘要本身始终保留
            while (request.maxApproxTokens() > 0 && estimate(merged) > request.maxApproxTokens()
                    && recentTurns.size() > 1) {
                recentTurns.remove(0);
                merged = build(systemMessages, recentTurns, summary, targetTokens, evidence);
            }
            if (request.maxApproxTokens() <= 0 || estimate(merged) <= request.maxApproxTokens()) {
                return new CompactedContext(merged, true, beforeTokens, estimate(merged),
                        summary.usage());
            }
        }

        // 摘要不可用或仍然超预算：回退到硬裁剪，绝不能把超长上下文直接发给模型
        return fallbackTrim(beforeTokens, request, summary.usage());
    }

    /**
     * 压缩单轮内的长工具循环：保留任务指令与最近几条消息，中间的抓取记录压成摘要。
     *
     * 工具调用和它的结果不会被拆开；切分点落在工具结果上时向前回退到发起调用的助手消息。
     */
    private CompactedContext compactLongTurn(List<ChatMessage> systemMessages, List<ChatMessage> turn,
                                             int beforeTokens, CompactionRequest request) {
        // 只有两条消息时没有中间记录可压，摘要会把最后一条回复也吞掉，直接走硬裁剪
        if (turn.size() <= 2) {
            return fallbackTrim(beforeTokens, request, ModelUsage.EMPTY);
        }
        int tailCount = Math.min(DEFAULT_KEEP_TAIL_MESSAGES, Math.max(turn.size() - 2, 0));
        int tailStart = Math.max(1, turn.size() - tailCount);
        while (tailStart > 1 && tailStart < turn.size()
                && turn.get(tailStart) instanceof ToolExecutionResultMessage) {
            tailStart--;
        }
        if (tailStart <= 1) {
            return fallbackTrim(beforeTokens, request, ModelUsage.EMPTY);
        }
        if (summaryCannotHelp(estimate(turn.subList(1, tailStart)), beforeTokens, request)) {
            return fallbackTrim(beforeTokens, request, ModelUsage.EMPTY);
        }
        int targetTokens = targetTokens(request.maxApproxTokens());
        List<List<ChatMessage>> middle = List.of(turn.subList(1, tailStart));
        String evidence = extractEvidence(middle, targetTokens);
        ContextSummarizer.Summary summary = summarize(middle, targetTokens);
        if (summary.usable()) {
            List<ChatMessage> merged = new ArrayList<>(systemMessages);
            merged.add(turn.get(0));
            merged.add(summaryMessage(summary, targetTokens, evidence));
            merged.addAll(turn.subList(tailStart, turn.size()));
            if (request.maxApproxTokens() <= 0 || estimate(merged) <= request.maxApproxTokens()) {
                return new CompactedContext(merged, true, beforeTokens, estimate(merged),
                        summary.usage());
            }
        }
        return fallbackTrim(beforeTokens, request, summary.usage());
    }

    /**
     * 判断摘要是否可能把上下文压回预算。
     *
     * 超出的部分如果本来就集中在保留的最近消息里（例如用户粘贴了一整篇长文），
     * 把旧轮次全部摘要掉也压不下来，此时调用模型只会白花钱；
     * 反复读取还会每次再调一次，必须直接走硬裁剪。
     */
    private boolean summaryCannotHelp(int olderTokens, int beforeTokens,
                                      CompactionRequest request) {
        int limit = request.maxApproxTokens();
        if (limit <= 0) {
            return false;
        }
        return olderTokens <= beforeTokens - limit;
    }

    /**
     * 回退到硬裁剪；摘要调用已经产生费用时仍然如实带回用量。
     */
    private CompactedContext fallbackTrim(int beforeTokens, CompactionRequest request,
                                          ModelUsage usage) {
        CompactedContext trimmed = fallback.compact(request);
        return new CompactedContext(trimmed.messages(), trimmed.changed(), beforeTokens,
                trimmed.afterTokens(), usage);
    }

    /**
     * 保留最近多少轮。
     *
     * 摘要本身也算一轮，所以按轮数限制压缩时最多保留 maxTurns - 1 轮，
     * 否则压缩后的轮数仍然超限，每读写一次记忆都会重复调用一次摘要模型。
     */
    private int recentTurnCount(int turnCount, int maxTurns) {
        int allowed = turnCount - 1;
        if (maxTurns > 0) {
            allowed = Math.min(allowed, maxTurns - 1);
        }
        return Math.min(keepRecentTurns, allowed);
    }

    /**
     * 是否已经超过轮次或 token 上限；任一配置为 0 表示不按该维度压缩。
     */
    private boolean overLimit(int tokens, int turnCount, CompactionRequest request) {
        if (request.maxApproxTokens() > 0 && tokens > request.maxApproxTokens()) {
            return true;
        }
        return request.maxTurns() > 0 && turnCount > request.maxTurns();
    }

    /**
     * 摘要目标长度取上下文预算的十分之一，并限制在固定区间内，防止摘要太小丢信息或太大没效果。
     */
    private int targetTokens(int maxApproxTokens) {
        if (maxApproxTokens <= 0) {
            return MAX_TARGET_TOKENS;
        }
        return Math.max(MIN_TARGET_TOKENS, Math.min(maxApproxTokens / 10, MAX_TARGET_TOKENS));
    }

    private List<ChatMessage> build(List<ChatMessage> systemMessages,
                                    List<List<ChatMessage>> recentTurns,
                                    ContextSummarizer.Summary summary, int targetTokens,
                                    String evidence) {
        List<ChatMessage> merged = new ArrayList<>(systemMessages);
        merged.add(summaryMessage(summary, targetTokens, evidence));
        merged.addAll(TurnWindowContextCompactor.flatten(List.of(), recentTurns));
        return merged;
    }

    /**
     * 把摘要包装成一条背景消息：先给摘要留出长度，再把自动提取的关键证据附在后面。
     * 证据块不参与摘要长度截断，否则模型漏写链接后还得重新抓页面。
     */
    private UserMessage summaryMessage(ContextSummarizer.Summary summary, int targetTokens,
                                       String evidence) {
        int totalChars = targetTokens * CharRatioTokenEstimator.DEFAULT_CHARS_PER_TOKEN;
        String evidenceBlock = StringUtils.isBlank(evidence)
                ? "" : "\n" + EVIDENCE_HEADER + evidence;
        int summaryChars = Math.max(totalChars - evidenceBlock.length(), MIN_SUMMARY_CHARS);
        return UserMessage.from(SUMMARY_HEADER
                + StringUtils.abbreviate(summary.text().strip(), summaryChars)
                + evidenceBlock);
    }

    /**
     * 调用摘要器；把上一份检查点作为增量底稿，并兜底实现抛出的异常，避免压缩把主流程打断。
     */
    private ContextSummarizer.Summary summarize(List<List<ChatMessage>> olderTurns, int targetTokens) {
        if (summarizer == null) {
            return ContextSummarizer.Summary.empty();
        }
        String previousSummary = "";
        List<List<ChatMessage>> records = new ArrayList<>();
        for (List<ChatMessage> turn : olderTurns) {
            List<ChatMessage> kept = new ArrayList<>();
            for (ChatMessage message : turn) {
                String previous = previousSummaryOf(message);
                if (previous != null) {
                    previousSummary = previous;
                    continue;
                }
                kept.add(message);
            }
            if (!kept.isEmpty()) {
                records.add(kept);
            }
        }
        String transcript = renderTranscript(records);
        if (StringUtils.isBlank(transcript)) {
            // 只有旧检查点、没有新记录时原样沿用，重新总结没有意义
            return previousSummary.isBlank()
                    ? ContextSummarizer.Summary.empty()
                    : new ContextSummarizer.Summary(previousSummary, ModelUsage.EMPTY);
        }
        try {
            ContextSummarizer.Summary summary = summarizer.summarize(
                    new ContextSummarizer.SummaryRequest(previousSummary, transcript, targetTokens));
            return summary == null ? ContextSummarizer.Summary.empty() : summary;
        } catch (RuntimeException e) {
            // 摘要只是成本优化，失败时退回硬裁剪，不中断正在进行的工作
            log.warn("context summary failed, reason={}", e.getMessage());
            return ContextSummarizer.Summary.empty();
        }
    }

    /**
     * 识别上一次压缩生成的检查点消息，取出正文用于增量更新。
     */
    private String previousSummaryOf(ChatMessage message) {
        if (!(message instanceof UserMessage userMessage)) {
            return null;
        }
        String text = userMessage.singleText();
        if (text == null || !text.startsWith(SUMMARY_HEADER)) {
            return null;
        }
        return text.substring(SUMMARY_HEADER.length()).strip();
    }

    /**
     * 从较早轮次里提取链接与状态码，去重后随检查点一起保留。
     */
    private String extractEvidence(List<List<ChatMessage>> turns, int targetTokens) {
        int limit = Math.min(MAX_EVIDENCE_CHARS, Math.max(targetTokens, MIN_SUMMARY_CHARS));
        LinkedHashSet<String> items = new LinkedHashSet<>();
        for (List<ChatMessage> turn : turns) {
            for (ChatMessage message : turn) {
                if (previousSummaryOf(message) == null) {
                    collectEvidence(message, items);
                }
            }
        }
        StringBuilder builder = new StringBuilder();
        for (String item : items) {
            String line = "- " + item + "\n";
            if (builder.length() + line.length() > limit) {
                break;
            }
            builder.append(line);
        }
        return builder.toString();
    }

    private void collectEvidence(ChatMessage message, LinkedHashSet<String> items) {
        String text = rawText(message);
        if (StringUtils.isBlank(text)) {
            return;
        }
        Matcher urlMatcher = URL_PATTERN.matcher(text);
        while (urlMatcher.find() && items.size() < MAX_EVIDENCE_ITEMS) {
            items.add(trimTrailing(urlMatcher.group()));
        }
        Matcher statusMatcher = STATUS_PATTERN.matcher(text);
        while (statusMatcher.find() && items.size() < MAX_EVIDENCE_ITEMS) {
            items.add(statusMatcher.group().replaceAll("\\s+", " "));
        }
    }

    /**
     * 去掉链接结尾常见的标点，避免模型把标点当成地址的一部分。
     */
    private String trimTrailing(String url) {
        int end = url.length();
        while (end > 0 && ".,;:!?)]}'\"，。；：、".indexOf(url.charAt(end - 1)) >= 0) {
            end--;
        }
        return url.substring(0, end);
    }

    /**
     * 消息的原始文本，用于证据提取；与摘要渲染不同，这里不做长度截断。
     */
    private String rawText(ChatMessage message) {
        if (message instanceof UserMessage userMessage) {
            return userMessage.singleText();
        }
        if (message instanceof AiMessage aiMessage) {
            StringBuilder builder = new StringBuilder(StringUtils.defaultString(aiMessage.text()));
            if (aiMessage.hasToolExecutionRequests()) {
                for (ToolExecutionRequest request : aiMessage.toolExecutionRequests()) {
                    builder.append(' ').append(request.arguments());
                }
            }
            return builder.toString();
        }
        if (message instanceof ToolExecutionResultMessage resultMessage) {
            return resultMessage.text();
        }
        return "";
    }

    /**
     * 把较早轮次渲染成摘要输入文本；超长时保留离当前最近的一段。
     */
    private String renderTranscript(List<List<ChatMessage>> olderTurns) {
        StringBuilder builder = new StringBuilder();
        for (List<ChatMessage> turn : olderTurns) {
            for (ChatMessage message : turn) {
                String line = renderMessage(message);
                if (StringUtils.isNotBlank(line)) {
                    builder.append(line).append('\n');
                }
            }
        }
        if (builder.length() <= maxTranscriptChars) {
            return builder.toString();
        }
        int start = builder.length() - maxTranscriptChars;
        if (Character.isLowSurrogate(builder.charAt(start))) {
            start++;
        }
        return EARLIER_OMITTED + builder.substring(start);
    }

    private String renderMessage(ChatMessage message) {
        if (message instanceof UserMessage userMessage) {
            return "用户：" + abbreviate(userMessage.singleText());
        }
        if (message instanceof AiMessage aiMessage) {
            StringBuilder builder = new StringBuilder("助手：")
                    .append(abbreviate(aiMessage.text()));
            if (aiMessage.hasToolExecutionRequests()) {
                String tools = aiMessage.toolExecutionRequests().stream()
                        .map(ToolExecutionRequest::name)
                        .distinct()
                        .collect(Collectors.joining("、"));
                builder.append("（调用工具：").append(tools).append("）");
            }
            return builder.toString();
        }
        if (message instanceof ToolExecutionResultMessage resultMessage) {
            return "工具 " + resultMessage.toolName() + " 结果：" + abbreviate(resultMessage.text());
        }
        return "";
    }

    private String abbreviate(String text) {
        return StringUtils.abbreviate(StringUtils.defaultString(text), MAX_MESSAGE_CHARS);
    }

    private int estimate(List<ChatMessage> messages) {
        return ChatMessageTokens.estimate(messages, estimator);
    }

    /**
     * 估算多轮消息的总 token；用于判断旧轮次是否能补上超出预算的部分。
     */
    private int estimateTurns(List<List<ChatMessage>> turns) {
        List<ChatMessage> merged = new ArrayList<>();
        for (List<ChatMessage> turn : turns) {
            merged.addAll(turn);
        }
        return estimate(merged);
    }
}
