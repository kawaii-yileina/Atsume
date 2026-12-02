package com.elaina.search.ai.trace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 模型调用正文脱敏测试：密钥、Cookie 和密码必须被替换，普通正文保持原样。
 *
 * @author elaina
 */
class LlmCallRedactorTest {

    private final LlmCallRedactor redactor = new LlmCallRedactor();

    @Test
    @DisplayName("Authorization 与 Bearer 凭证被掩码")
    void should_mask_authorization() {
        String text = "请求头 Authorization: Bearer abcdef1234567890\n另外 Bearer tokenvalue123456";

        String masked = redactor.apply(text);

        assertFalse(masked.contains("abcdef1234567890"));
        assertFalse(masked.contains("tokenvalue123456"));
        assertTrue(masked.contains("Authorization"));
        assertTrue(masked.contains(LlmCallRedactor.MASK));
    }

    @Test
    @DisplayName("Cookie 与 JSON 密钥字段被掩码")
    void should_mask_cookie_and_secret_fields() {
        String text = "Cookie: session=abcd1234; uid=42\n"
                + "{\"apiKey\":\"key-123456789\",\"password\":\"pass123456\",\"name\":\"正常内容\"}";

        String masked = redactor.apply(text);

        assertFalse(masked.contains("session=abcd1234"));
        assertFalse(masked.contains("key-123456789"));
        assertFalse(masked.contains("pass123456"));
        assertTrue(masked.contains("\"name\":\"正常内容\""));
    }

    @Test
    @DisplayName("JSON 形态的 Authorization 与 Basic 凭证整段掩码")
    void should_mask_json_authorization() {
        String text = "{\"Authorization\":\"Basic dXNlcjpwYXNzd29yZA==\"}\n"
                + "{\"authorization\": \"ApiKey abcdef123456\"}";

        String masked = redactor.apply(text);

        assertFalse(masked.contains("dXNlcjpwYXNzd29yZA=="), masked);
        assertFalse(masked.contains("abcdef123456"), masked);
        assertTrue(masked.contains("\"Authorization\""), masked);
        assertTrue(masked.contains(LlmCallRedactor.MASK), masked);
    }

    @Test
    @DisplayName("JSON 形态的 Cookie 字段整段掩码")
    void should_mask_json_cookie() {
        String masked = redactor.apply("{\"Cookie\":\"session=abcd1234; uid=42\"}");

        assertFalse(masked.contains("session=abcd1234"), masked);
        assertTrue(masked.contains("\"Cookie\""), masked);
    }

    @Test
    @DisplayName("sk- 开头的密钥被掩码")
    void should_mask_sk_key() {
        String masked = redactor.apply("key=sk-1234567890abcdefghij");

        assertFalse(masked.contains("sk-1234567890abcdefghij"));
    }

    @Test
    @DisplayName("普通页面文本不被误改")
    void should_keep_plain_text() {
        String text = "列表页选择器为 .item，详情页地址 https://example.com/detail/1，HTTP 200";

        assertTrue(text.equals(redactor.apply(text)));
    }
}
