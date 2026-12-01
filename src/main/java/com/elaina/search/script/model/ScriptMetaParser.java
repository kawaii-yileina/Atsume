package com.elaina.search.script.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.apache.commons.lang3.StringUtils;

/**
 * 脚本头部元数据解析器。
 *
 * 解析分四步：定位注释块、去掉注释装饰、抽取 JSON、映射并校验字段。
 * 生成模型常写成 JSDoc 风格（{@code /** @atsume-script ... *&#47;}）或把 filters 写成对象数组，
 * 这里在解析阶段归一化，避免因为格式差异直接判成“缺少元数据”。
 *
 * @author elaina
 */
public final class ScriptMetaParser {

    /**
     * 元数据标记。允许前面带 {@code @}，因此直接匹配标记本身。
     * 生成阶段也用它判断模型是否直接给出了整篇脚本。
     */
    public static final String TAG = "atsume-script";

    /**
     * 任意注释块；DOTALL 让多行 JSON 落在同一个匹配里。
     */
    private static final Pattern COMMENT_BLOCK = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);

    /**
     * 解析失败时附带的正确写法，模型可以直接照着改。
     */
    private static final String TEMPLATE_HINT = "正确写法：/* atsume-script\n"
            + "{\"name\":\"example\",\"searchType\":\"illustration\",\"displayName\":\"示例\","
            + "\"requiresAuth\":false,\"allowedHosts\":[\"example.com\"],\"filters\":[\"pageSize\"]}\n*/";

    private ScriptMetaParser() {
    }

    /**
     * 解析元数据；缺失或非法时返回 null。
     *
     * 需要具体错误说明时用 {@link #parseDetailed(String)}。
     */
    public static ScriptMeta parse(String content) {
        return parseDetailed(content).meta();
    }

    /**
     * 解析元数据并返回可执行的错误说明。
     */
    public static ScriptMetaParseResult parseDetailed(String content) {
        if (StringUtils.isBlank(content)) {
            return ScriptMetaParseResult.invalid("脚本内容为空");
        }
        String json = extractJson(content);
        if (json == null) {
            return ScriptMetaParseResult.invalid("找不到 atsume-script 元数据块。" + TEMPLATE_HINT);
        }
        JsonNode node;
        try {
            node = JsonUtils.readTree(json);
        } catch (RuntimeException e) {
            return ScriptMetaParseResult.invalid("元数据 JSON 无法解析：" + rootMessage(e)
                    + "。" + TEMPLATE_HINT);
        }
        if (node == null || !node.isObject()) {
            return ScriptMetaParseResult.invalid("元数据必须是 JSON 对象。" + TEMPLATE_HINT);
        }
        try {
            normalizeFilters(node);
        } catch (IllegalArgumentException e) {
            return ScriptMetaParseResult.invalid(e.getMessage());
        }
        ScriptMeta meta;
        try {
            meta = JsonUtils.fromJson(node.toString(), ScriptMeta.class);
        } catch (RuntimeException e) {
            return ScriptMetaParseResult.invalid("元数据字段类型不正确：" + rootMessage(e)
                    + "。" + TEMPLATE_HINT);
        }
        if (meta == null || StringUtils.isBlank(meta.getName())) {
            return ScriptMetaParseResult.invalid("元数据缺少 name。" + TEMPLATE_HINT);
        }
        return ScriptMetaParseResult.ok(meta);
    }

    /**
     * 在注释块里找元数据 JSON。
     *
     * 标准写法和 JSDoc 写法都落在同一个注释块里，先去装饰再截取 JSON，
     * 这样新增一种注释风格不需要再加一套正则。
     */
    private static String extractJson(String content) {
        Matcher matcher = COMMENT_BLOCK.matcher(content);
        while (matcher.find()) {
            String block = matcher.group();
            int tagIndex = block.indexOf(TAG);
            if (tagIndex < 0) {
                continue;
            }
            String normalized = removeCommentDecoration(block.substring(tagIndex + TAG.length()));
            String json = firstJsonObject(normalized);
            if (json != null) {
                return json;
            }
        }
        return null;
    }

    /**
     * 从文本里截取第一个完整的 JSON 对象。
     *
     * 不能简单取最后一个 {@code }}：注释块后面可能跟着说明文字，里面也可能有花括号。
     * 这里做一次括号配对，并跳过字符串里的花括号和转义字符。
     */
    private static String firstJsonObject(String text) {
        int start = text.indexOf('{');
        if (start < 0) {
            return null;
        }
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start; index < text.length(); index++) {
            char current = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return text.substring(start, index + 1);
            }
        }
        return null;
    }

    /**
     * 去掉 JSDoc 每行开头的 {@code *}，让 JSON 变成普通文本。
     */
    private static String removeCommentDecoration(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (String line : text.split("\n", -1)) {
            String cleaned = line.stripLeading();
            if (cleaned.startsWith("*")) {
                cleaned = cleaned.substring(1).stripLeading();
            }
            builder.append(cleaned).append('\n');
        }
        return builder.toString();
    }

    /**
     * filters 归一化为字符串数组。
     *
     * 契约要求写统一筛选维度（如 pageSize、sort），但生成模型常写成带 label 的对象；
     * 这里取 key 保留语义，其余字段本来也不参与运行时。
     */
    private static void normalizeFilters(JsonNode node) {
        JsonNode filters = node.get("filters");
        if (filters == null || !filters.isArray()) {
            return;
        }
        ArrayNode normalized = JsonUtils.getMapper().createArrayNode();
        for (JsonNode item : filters) {
            if (item.isTextual()) {
                normalized.add(item.asText());
                continue;
            }
            if (item.isObject() && item.hasNonNull("key")) {
                normalized.add(item.get("key").asText());
                continue;
            }
            throw new IllegalArgumentException("filters 每一项必须是字符串或带 key 的对象");
        }
        ((ObjectNode) node).set("filters", normalized);
    }

    /**
     * 取最内层异常消息，Jackson 的外层消息只有“反序列化失败”，对模型没有帮助。
     */
    private static String rootMessage(Throwable error) {
        Throwable current = error;
        String message = error == null ? "" : error.getMessage();
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
            if (StringUtils.isNotBlank(current.getMessage())) {
                message = current.getMessage();
            }
        }
        return StringUtils.abbreviate(StringUtils.defaultIfBlank(message, "未知错误"), 200);
    }
}
