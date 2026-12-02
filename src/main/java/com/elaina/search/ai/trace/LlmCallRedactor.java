package com.elaina.search.ai.trace;

import java.util.List;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

/**
 * 模型调用正文脱敏。
 *
 * 页面 HTML 与用户消息里可能夹带 Authorization、Cookie、接口密钥和密码，
 * 这些内容一旦落库就会长期留在本地数据库中。这里按常见字段名和值形态做确定性替换，
 * 其余正文保持原样，保证排查时仍能还原模型看到的真实内容。
 *
 * @author elaina
 */
@Component
public class LlmCallRedactor {

    /**
     * 统一掩码，避免不同规则产生不同占位符后难以搜索。
     */
    public static final String MASK = "***";

    private static final List<Rule> RULES = List.of(
            // HTTP 头 / JSON 字段：Authorization 的值整段掩码，覆盖 Bearer、Basic、ApiKey 等方案
            new Rule(Pattern.compile("(?i)([\"']?authorization[\"']?\\s*[:=]\\s*"
                            + "(?:(?:bearer|basic|apikey|digest)\\s+)?)"
                            + "(?:\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|[^\\s\"',;}]+)"),
                    "$1" + MASK),
            // HTTP 头 / JSON 字段：Cookie / Set-Cookie 整行值
            new Rule(Pattern.compile("(?i)([\"']?(?:set-)?cookie[\"']?\\s*[:=]\\s*)"
                            + "(?:\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|[^\\r\\n\"'}]+)"),
                    "$1" + MASK),
            // JSON 或查询参数中的密钥字段；值太短时不处理，避免误伤普通业务字段
            new Rule(Pattern.compile("(?i)([\"']?(?:api[_-]?key|apikey|access[_-]?token|"
                            + "refresh[_-]?token|secret|password|passwd|token)[\"']?\\s*[:=]\\s*[\"']?)"
                            + "([^\\s\"',};&]{6,})"),
                    "$1" + MASK),
            // 纯文本里出现的 Bearer 凭证
            new Rule(Pattern.compile("(?i)\\bbearer\\s+[A-Za-z0-9._~+/=-]{8,}"),
                    "Bearer " + MASK),
            // OpenAI 兼容服务的常见密钥格式
            new Rule(Pattern.compile("\\bsk-[A-Za-z0-9_-]{12,}\\b"), "sk-" + MASK));

    /**
     * 对一段文本执行全部脱敏规则；空值原样返回。
     */
    public String apply(String text) {
        if (StringUtils.isEmpty(text)) {
            return text;
        }
        String result = text;
        for (Rule rule : RULES) {
            result = rule.pattern().matcher(result).replaceAll(rule.replacement());
        }
        return result;
    }

    private record Rule(Pattern pattern, String replacement) {
    }
}
