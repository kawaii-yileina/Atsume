package com.elaina.search.script.doctor.profile;

import com.elaina.search.utils.text.JsonTextRepair;
import com.elaina.search.utils.text.JsonUtils;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * 站点画像解析器：把摘要模型的输出收敛成 {@link SiteProfile}。
 *
 * 模型可能带代码块围栏或前后解释，这里只截取第一个完整 JSON 对象；
 * 解析失败直接抛出，由调用方决定重试还是终止，不返回半成品画像。
 *
 * @author elaina
 */
@Slf4j
public final class SiteProfileParser {

    private SiteProfileParser() {
    }

    /**
     * 解析画像 JSON。
     *
     * @param raw 模型原始输出
     * @return 规范化后的画像
     * @throws IllegalArgumentException 输出不是合法 JSON 对象，或没有任何可验证事实
     */
    public static SiteProfile parse(String raw) {
        String json = extractJsonObject(raw);
        if (StringUtils.isBlank(json)) {
            throw new IllegalArgumentException("模型输出里没有 JSON 对象");
        }
        SiteProfile profile;
        try {
            profile = JsonUtils.fromJson(json, SiteProfile.class);
        } catch (RuntimeException first) {
            profile = parseRepaired(json, first);
        }
        if (profile == null || !profile.hasEvidence()) {
            throw new IllegalArgumentException("站点画像没有可验证事实");
        }
        return profile;
    }

    /**
     * 严格解析失败后，尝试转义字符串内部的裸引号再解析一次。
     *
     * 只修复文本层面能确定的问题；修复后仍失败或内容没有变化时，保留第一次的失败原因。
     */
    private static SiteProfile parseRepaired(String json, RuntimeException first) {
        String repaired = JsonTextRepair.escapeInnerQuotes(json);
        if (repaired.equals(json)) {
            throw new IllegalArgumentException("站点画像 JSON 无法解析: " + first.getMessage(), first);
        }
        try {
            SiteProfile profile = JsonUtils.fromJson(repaired, SiteProfile.class);
            log.warn("site profile JSON had unescaped quotes, repaired before parsing");
            return profile;
        } catch (RuntimeException second) {
            throw new IllegalArgumentException("站点画像 JSON 无法解析: " + first.getMessage(), first);
        }
    }

    /**
     * 从任意文本中截取第一个 JSON 对象；没有时返回空串。
     */
    static String extractJsonObject(String raw) {
        String text = StringUtils.trimToEmpty(raw);
        if (StringUtils.isBlank(text)) {
            return "";
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return "";
        }
        return text.substring(start, end + 1);
    }
}
