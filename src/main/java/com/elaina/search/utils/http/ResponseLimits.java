package com.elaina.search.utils.http;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 响应体读取上限与文本解码。
 *
 * 后端堆很小，上游响应必须先限量再读入内存：
 * 直接把整个响应读成字节数组再判断长度，几 GB 的响应会先把堆打满。
 *
 * @author elaina
 */
public final class ResponseLimits {

    /**
     * HTML 里常见的 charset 声明：{@code <meta charset="gbk">}
     * 或 {@code <meta http-equiv="Content-Type" content="text/html; charset=gb2312">}。
     */
    private static final Pattern META_CHARSET = Pattern.compile(
            "(?i)charset\\s*=\\s*[\"']?\\s*([a-z0-9._:-]+)");

    /**
     * 只在正文开头找 charset 声明，避免把正文里碰巧出现的 charset= 当成声明。
     */
    private static final int CHARSET_SNIFF_BYTES = 4096;

    private ResponseLimits() {
    }

    /**
     * 最多读 {@code maxBytes} 字节；超过时抛 {@link ResponseTooLargeException}。
     *
     * 多读 1 字节是为了区分“正好读满”和“还有更多内容”，
     * 否则脚本会拿到半截响应，只在 JSON 解析阶段报一句无关的错误。
     */
    public static byte[] readBytes(InputStream input, int maxBytes) throws IOException {
        if (maxBytes < 0) {
            throw new IllegalArgumentException("响应上限不能为负数");
        }
        int probe = maxBytes == Integer.MAX_VALUE ? maxBytes : maxBytes + 1;
        byte[] bytes = input.readNBytes(probe);
        if (bytes.length > maxBytes) {
            throw new ResponseTooLargeException(maxBytes);
        }
        return bytes;
    }

    /**
     * 按 UTF-8 解码；只有确认目标站点是 UTF-8 时才能用这个重载。
     */
    public static String readText(InputStream input, int maxBytes) throws IOException {
        return new String(readBytes(input, maxBytes), StandardCharsets.UTF_8);
    }

    /**
     * 按响应头里的 charset 解码，缺失时再看 BOM 和 HTML meta，最后回落 UTF-8。
     *
     * 中文采集站大量使用 GBK/GB2312，固定 UTF-8 会让脚本拿到乱码，
     * 正则匹配和 JSON 解析都会失败。
     */
    public static String readText(InputStream input, int maxBytes, String contentType) throws IOException {
        return decode(readBytes(input, maxBytes), contentType);
    }

    /**
     * 把响应字节解码成文本。
     */
    public static String decode(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        Charset charset = detectCharset(bytes, contentType);
        int offset = bomLength(bytes);
        return new String(bytes, offset, bytes.length - offset, charset);
    }

    private static int bomLength(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return 3;
        }
        if (bytes.length >= 2
                && ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE
                || (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF)) {
            return 2;
        }
        return 0;
    }

    static Charset detectCharset(byte[] bytes, String contentType) {
        Charset bom = charsetFromBom(bytes);
        if (bom != null) {
            return bom;
        }
        Charset declared = parseCharset(contentType);
        if (declared != null) {
            return declared;
        }
        // 只有 HTML/XML 才值得嗅探 meta；JSON 按 UTF-8（RFC 8259 默认）处理。
        if (looksLikeMarkup(bytes, contentType)) {
            int limit = Math.min(bytes.length, CHARSET_SNIFF_BYTES);
            String head = new String(bytes, 0, limit, StandardCharsets.ISO_8859_1);
            Matcher matcher = META_CHARSET.matcher(head);
            if (matcher.find()) {
                Charset fromMeta = toCharset(matcher.group(1));
                if (fromMeta != null) {
                    return fromMeta;
                }
            }
        }
        return StandardCharsets.UTF_8;
    }

    private static boolean looksLikeMarkup(byte[] bytes, String contentType) {
        if (contentType != null) {
            String lower = contentType.toLowerCase(Locale.ROOT);
            if (lower.contains("html") || lower.contains("xml")) {
                return true;
            }
        }
        int limit = Math.min(bytes.length, 64);
        for (int i = 0; i < limit; i++) {
            byte value = bytes[i];
            if (value == '<') {
                return true;
            }
            if (!Character.isWhitespace(value)) {
                return false;
            }
        }
        return false;
    }

    private static Charset parseCharset(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        Matcher matcher = META_CHARSET.matcher(contentType);
        return matcher.find() ? toCharset(matcher.group(1)) : null;
    }

    private static Charset charsetFromBom(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return StandardCharsets.UTF_8;
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return StandardCharsets.UTF_16LE;
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return StandardCharsets.UTF_16BE;
        }
        return null;
    }

    /**
     * 统一把常见别名映射到覆盖更全的字符集：
     * GB2312 声明经常夹带 GBK 才有的字符，直接按 GB2312 解码会得到替换符。
     */
    private static Charset toCharset(String name) {
        if (name == null) {
            return null;
        }
        String normalized = name.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return null;
        }
        if (normalized.startsWith("gb2312") || normalized.startsWith("gb_2312")
                || normalized.equals("gbk") || normalized.equals("cp936")
                || normalized.equals("x-gbk") || normalized.equals("ms936")) {
            return Charset.forName("GBK");
        }
        if (normalized.equals("gb18030")) {
            return Charset.forName("GB18030");
        }
        try {
            return Charset.forName(normalized);
        } catch (RuntimeException e) {
            // 站点声明了不存在的字符集时不要抛异常，回落 UTF-8 让上层继续处理。
            return null;
        }
    }

    /**
     * 响应超过上限。继承 IOException，让调用方现有的异常分支继续生效。
     */
    public static final class ResponseTooLargeException extends IOException {

        private final int limitBytes;

        public ResponseTooLargeException(int limitBytes) {
            super("响应超过上限 " + limitBytes + " 字节");
            this.limitBytes = limitBytes;
        }

        public int limitBytes() {
            return limitBytes;
        }
    }
}
