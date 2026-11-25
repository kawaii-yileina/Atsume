package com.elaina.search.service.work.danmaku;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * B 站弹幕 XML 与 bangumi-data 的纯解析逻辑。
 *
 * 单独拆出来是为了能在单元测试里用固定样本覆盖解压、XML 和映射，
 * 不需要真的访问 B 站。
 *
 * @author elaina
 */
public final class BilibiliDanmakuParser {

    private BilibiliDanmakuParser() {
    }

    /**
     * 解压 B 站弹幕响应。
     *
     * comment.bilibili.com 对 XML 使用 raw deflate，但也可能返回普通 XML
     * 或 gzip，三种都要兼容。
     */
    public static byte[] decompress(byte[] body) throws IOException {
        if (body == null || body.length == 0) {
            return new byte[0];
        }
        final int first = body[0] & 0xFF;
        if (first == '<') {
            return body;
        }
        if (first == 0x1F && body.length > 1 && (body[1] & 0xFF) == 0x8B) {
            try (GZIPInputStream input = new GZIPInputStream(
                    new ByteArrayInputStream(body))) {
                return readAll(input);
            }
        }
        // zlib 头是 0x78，并且前两字节可以组成 31 的倍数。
        if (first == 0x78 && body.length > 1
                && (((body[0] & 0xFF) << 8) + (body[1] & 0xFF)) % 31 == 0) {
            try (InflaterInputStream input = new InflaterInputStream(
                    new ByteArrayInputStream(body))) {
                return readAll(input);
            }
        }
        // 其余按 raw deflate 处理，B 站当前实际返回的就是这种。
        try (InflaterInputStream input = new InflaterInputStream(
                new ByteArrayInputStream(body), new Inflater(true))) {
            return readAll(input);
        }
    }

    private static byte[] readAll(java.io.InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        input.transferTo(output);
        return output.toByteArray();
    }

    /**
     * 解析 B 站 XML 弹幕。
     *
     * 只保留能正常显示的滚动、顶部和底部弹幕；高级弹幕、代码弹幕和 BAS
     * 弹幕 canvas_danmaku 画不了，直接跳过。
     */
    public static List<DanmakuCommentVO> parseComments(byte[] xml, int limit)
            throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature(
                "http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature(
                "http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature(
                "http://xml.org/sax/features/external-parameter-entities", false);
        factory.setExpandEntityReferences(false);

        Document document = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml));
        NodeList nodes = document.getElementsByTagName("d");
        int max = limit <= 0 ? 8_000 : limit;
        List<DanmakuCommentVO> comments = new ArrayList<>(
                Math.min(nodes.getLength(), 512));
        for (int index = 0; index < nodes.getLength() && comments.size() < max;
                index++) {
            Element item = (Element) nodes.item(index);
            String content = item.getTextContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            String[] parts = item.getAttribute("p").split(",");
            if (parts.length < 4) {
                continue;
            }
            int mode;
            double time;
            int color;
            try {
                time = Double.parseDouble(parts[0]);
                mode = Integer.parseInt(parts[1]);
                color = Integer.parseInt(parts[3]);
            } catch (NumberFormatException ignored) {
                // 单条数据异常时跳过，不影响整集弹幕。
                continue;
            }
            // 1/2/3 是普通滚动，4 底部，5 顶部，6 逆向滚动。
            if (mode != 1 && mode != 2 && mode != 3 && mode != 4
                    && mode != 5 && mode != 6) {
                continue;
            }
            if (mode == 6) {
                mode = 1;
            }
            comments.add(new DanmakuCommentVO(time, mode, color,
                    content.trim()));
        }
        return comments;
    }

    /**
     * 从 bangumi-data 的某个月份分片里找到 Bangumi 条目对应的 B 站 season_id。
     *
     * @return 没找到返回 null
     */
    public static String findBilibiliSeasonId(String monthItemsJson,
                                               long bangumiId) {
        if (monthItemsJson == null || monthItemsJson.isBlank()) {
            return null;
        }
        JsonNode items = JsonUtils.readTree(monthItemsJson);
        if (items == null || !items.isArray()) {
            return null;
        }
        String target = String.valueOf(bangumiId);
        for (JsonNode item : items) {
            String bilibiliId = null;
            boolean bangumiMatched = false;
            for (JsonNode site : item.path("sites")) {
                String name = site.path("site").asText("");
                if ("bangumi".equals(name) && target.equals(site.path("id").asText())) {
                    bangumiMatched = true;
                }
                if ("bilibili".equals(name)) {
                    bilibiliId = site.path("id").asText("");
                }
            }
            if (bangumiMatched && bilibiliId != null && !bilibiliId.isBlank()) {
                return bilibiliId;
            }
        }
        return null;
    }

    /** 给测试和日志用：把 XML 统一转成 UTF-8 字符串。 */
    public static String toText(byte[] xml) {
        return new String(xml, StandardCharsets.UTF_8);
    }
}
