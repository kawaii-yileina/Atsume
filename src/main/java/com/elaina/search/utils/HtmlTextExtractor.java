package com.elaina.search.utils;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * HTML 正文提取工具：去脚本/样式后取纯文本并截断
 * <p>可复用：AI 侦察把页面转成可读文本、爬虫正文抽取等。</p>
 *
 * @author elaina
 */
public final class HtmlTextExtractor {

    private HtmlTextExtractor() {
    }

    /**
     * 提取纯文本并截断到 maxChars
     */
    public static String toPlainText(String html, int maxChars) {
        if (html == null || html.isBlank()) {
            return "";
        }
        Document doc = Jsoup.parse(html);
        doc.select("script,style,noscript,svg").remove();
        String text = doc.body() != null ? doc.body().text() : doc.text();
        if (maxChars > 0 && text.length() > maxChars) {
            return text.substring(0, maxChars);
        }
        return text;
    }
}
