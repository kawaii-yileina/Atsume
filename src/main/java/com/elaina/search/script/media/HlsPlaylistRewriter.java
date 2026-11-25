package com.elaina.search.script.media;

import java.net.URI;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * m3u8 播放列表改写：把分片、子列表、密钥和初始化段都改写成本地代理地址。
 *
 * 只改写 URL，不动其他标签和顺序。相对地址按播放列表自身地址解析，
 * 这样 CDN 使用相对分片路径时也能正确落到代理上。
 *
 * @author elaina
 */
public final class HlsPlaylistRewriter {

    /**
     * 带 URI 属性的标签：EXT-X-KEY、EXT-X-MAP、EXT-X-MEDIA、EXT-X-I-FRAME-STREAM-INF 等。
     */
    private static final Pattern URI_ATTRIBUTE = Pattern.compile("URI=\"([^\"]+)\"");

    private HlsPlaylistRewriter() {
    }

    public static String rewrite(String playlist, URI baseUri, Function<URI, String> proxyUrlFactory) {
        if (playlist == null || baseUri == null) {
            return playlist;
        }
        String content = playlist.startsWith("\uFEFF") ? playlist.substring(1) : playlist;
        String[] lines = content.replace("\r\n", "\n").split("\n", -1);
        int lineCount = lines.length;
        // split 保留末尾空串，这里去掉它，避免输出多一个空行
        if (lineCount > 0 && lines[lineCount - 1].isEmpty()) {
            lineCount--;
        }
        StringBuilder rewritten = new StringBuilder(content.length() + 256);
        for (int i = 0; i < lineCount; i++) {
            String line = lines[i];
            if (line.isBlank()) {
                rewritten.append('\n');
                continue;
            }
            if (line.startsWith("#")) {
                rewritten.append(rewriteAttributes(line, baseUri, proxyUrlFactory));
            } else {
                rewritten.append(proxyUrlFactory.apply(baseUri.resolve(line.trim())));
            }
            rewritten.append('\n');
        }
        return rewritten.toString();
    }

    private static String rewriteAttributes(String line, URI baseUri, Function<URI, String> proxyUrlFactory) {
        if (!line.contains("URI=\"")) {
            return line;
        }
        Matcher matcher = URI_ATTRIBUTE.matcher(line);
        StringBuilder builder = new StringBuilder(line.length() + 64);
        while (matcher.find()) {
            URI target = baseUri.resolve(matcher.group(1).trim());
            matcher.appendReplacement(builder,
                    Matcher.quoteReplacement("URI=\"" + proxyUrlFactory.apply(target) + "\""));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }
}
