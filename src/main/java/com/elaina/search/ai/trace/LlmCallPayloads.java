package com.elaina.search.ai.trace;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.utils.text.JsonUtils;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;

import lombok.extern.slf4j.Slf4j;

/**
 * 模型调用正文编码。
 *
 * 不用 Jackson 直接序列化 LangChain4j 消息：这些类没有稳定的序列化契约，
 * 直接映射会输出内部字段。这里显式挑选排查需要的内容，并把工具参数、思考内容单独成列，
 * 让数据库里的 JSON 可以直接阅读，而不是一堆转义后的对象字符串。
 *
 * @author elaina
 */
@Slf4j
public final class LlmCallPayloads {

    private LlmCallPayloads() {
    }

    /**
     * 编码完整请求：模型参数、消息列表和工具声明。
     */
    public static String encodeRequest(ChatRequest request, LlmCallRedactor redactor) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", request.modelName());
        payload.put("temperature", request.temperature());
        payload.put("topP", request.topP());
        payload.put("topK", request.topK());
        payload.put("frequencyPenalty", request.frequencyPenalty());
        payload.put("presencePenalty", request.presencePenalty());
        payload.put("maxOutputTokens", request.maxOutputTokens());
        payload.put("stopSequences", request.stopSequences());
        payload.put("toolChoice", request.toolChoice() == null ? null : request.toolChoice().name());
        payload.put("responseFormat", request.responseFormat() == null
                ? null : request.responseFormat().toString());
        payload.put("messages", encodeMessages(request.messages(), redactor));
        payload.put("tools", encodeTools(request.toolSpecifications()));
        return JsonUtils.toJson(payload);
    }

    /**
     * 编码响应中的工具调用；没有工具调用时返回 null，避免写入无意义的空数组。
     */
    public static String encodeToolCalls(List<ToolExecutionRequest> requests, LlmCallRedactor redactor) {
        if (requests == null || requests.isEmpty()) {
            return null;
        }
        return JsonUtils.toJson(encodeToolRequests(requests, redactor));
    }

    private static List<Map<String, Object>> encodeMessages(List<ChatMessage> messages,
                                                            LlmCallRedactor redactor) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (messages == null) {
            return items;
        }
        for (ChatMessage message : messages) {
            items.add(encodeMessage(message, redactor));
        }
        return items;
    }

    private static Map<String, Object> encodeMessage(ChatMessage message, LlmCallRedactor redactor) {
        Map<String, Object> item = new LinkedHashMap<>();
        if (message instanceof SystemMessage systemMessage) {
            item.put("type", "system");
            item.put("text", redactor.apply(systemMessage.text()));
            return item;
        }
        if (message instanceof UserMessage userMessage) {
            item.put("type", "user");
            item.put("text", redactor.apply(userText(userMessage)));
            return item;
        }
        if (message instanceof AiMessage aiMessage) {
            item.put("type", "ai");
            item.put("text", redactor.apply(aiMessage.text()));
            item.put("thinking", redactor.apply(aiMessage.thinking()));
            List<Map<String, Object>> toolCalls = encodeToolRequests(
                    aiMessage.toolExecutionRequests(), redactor);
            if (!toolCalls.isEmpty()) {
                item.put("toolCalls", toolCalls);
            }
            return item;
        }
        if (message instanceof ToolExecutionResultMessage resultMessage) {
            item.put("type", "tool");
            item.put("toolName", resultMessage.toolName());
            item.put("toolCallId", resultMessage.id());
            item.put("text", redactor.apply(resultMessage.text()));
            item.put("error", resultMessage.isError());
            return item;
        }
        item.put("type", message == null || message.type() == null
                ? "unknown" : message.type().name().toLowerCase());
        item.put("text", redactor.apply(message == null ? null : message.toString()));
        return item;
    }

    private static List<Map<String, Object>> encodeToolRequests(List<ToolExecutionRequest> requests,
                                                                LlmCallRedactor redactor) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (requests == null) {
            return items;
        }
        for (ToolExecutionRequest request : requests) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", request.id());
            item.put("name", request.name());
            item.put("arguments", redactor.apply(request.arguments()));
            items.add(item);
        }
        return items;
    }

    private static List<Object> encodeTools(List<ToolSpecification> tools) {
        List<Object> items = new ArrayList<>();
        if (tools == null) {
            return items;
        }
        for (ToolSpecification tool : tools) {
            try {
                items.add(JsonUtils.readTree(tool.toJson()));
            } catch (RuntimeException e) {
                // 某个工具的 schema 无法解析时仍保留名称，避免整次请求快照丢失
                log.debug("tool specification encode failed, tool={}, reason={}", tool.name(), e.getMessage());
                Map<String, Object> fallback = new LinkedHashMap<>();
                fallback.put("name", tool.name());
                fallback.put("description", tool.description());
                items.add(fallback);
            }
        }
        return items;
    }

    private static String userText(UserMessage message) {
        if (message.hasSingleText()) {
            return message.singleText();
        }
        if (message.contents() == null) {
            return "";
        }
        // 多模态消息只记录文本内容和内容类型，图片等二进制内容不写库，避免审计表被 base64 撑爆
        List<String> parts = new ArrayList<>();
        for (Content content : message.contents()) {
            if (content instanceof TextContent textContent) {
                parts.add(textContent.text());
            } else {
                parts.add("[" + (content == null || content.type() == null
                        ? "unknown" : content.type().name().toLowerCase()) + "]");
            }
        }
        return String.join("\n", parts);
    }
}
