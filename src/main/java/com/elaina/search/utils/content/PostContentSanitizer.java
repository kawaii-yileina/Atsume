package com.elaina.search.utils.content;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

/**
 * 帖子富文本清洗与纯文本提取。
 *
 * @author elaina
 */
public final class PostContentSanitizer {

    private static final Safelist SAFELIST = Safelist.relaxed()
            .addTags("u", "s", "mark", "video", "audio", "source", "colgroup", "col")
            .addAttributes("a", "target", "rel")
            .addAttributes("img", "src", "alt", "title", "width", "height")
            .addAttributes("col", "span", "width")
            .addAttributes("video", "src", "poster", "controls", "width", "height", "preload")
            .addAttributes("audio", "src", "controls", "preload")
            .addAttributes("source", "src", "type")
            .addProtocols("img", "src", "http", "https")
            .addProtocols("video", "src", "http", "https")
            .addProtocols("audio", "src", "http", "https")
            .addProtocols("source", "src", "http", "https")
            .addProtocols("a", "href", "http", "https", "mailto");

    private PostContentSanitizer() {
    }

    public static String sanitize(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        Document.OutputSettings outputSettings = new Document.OutputSettings()
                .prettyPrint(false);
        return Jsoup.clean(html, "", SAFELIST, outputSettings).trim();
    }

    public static String plainText(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        return Jsoup.parse(html).text().trim();
    }

    public static boolean hasMedia(String html) {
        if (html == null || html.isBlank()) {
            return false;
        }
        return !Jsoup.parse(html).select("img, video, audio").isEmpty();
    }
}
