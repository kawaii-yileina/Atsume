package com.elaina.search.service.work.danmaku;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import com.elaina.search.model.vo.animeVO.DanmakuCommentVO;

import org.junit.jupiter.api.Test;

/**
 * B 站弹幕解析与 bangumi-data 映射的单元测试。
 *
 * @author elaina
 */
class BilibiliDanmakuParserTest {

    private static byte[] deflate(String text) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try (DeflaterOutputStream stream = new DeflaterOutputStream(output, deflater)) {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
        }
        deflater.end();
        return output.toByteArray();
    }

    @Test
    void 解压rawDeflate并解析弹幕() throws Exception {
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <i>
                  <d p="12.34000,1,25,16777215,1,0,abc,1">普通弹幕</d>
                  <d p="20.00000,5,25,255,1,0,abc,2">顶部弹幕</d>
                  <d p="30.00000,4,25,65280,1,0,abc,3">底部弹幕</d>
                  <d p="40.00000,7,25,255,1,0,abc,4">高级弹幕</d>
                  <d p="50.00000,1,25">字段不足</d>
                </i>
                """;
        byte[] body = deflate(xml);
        byte[] plain = BilibiliDanmakuParser.decompress(body);
        List<DanmakuCommentVO> comments = BilibiliDanmakuParser.parseComments(
                plain, 100);
        assertEquals(3, comments.size());
        assertEquals("普通弹幕", comments.get(0).getContent());
        assertEquals(12.34, comments.get(0).getTime(), 0.001);
        assertEquals(16777215, comments.get(0).getColor());
        assertEquals(5, comments.get(1).getMode());
        assertEquals(4, comments.get(2).getMode());
    }

    @Test
    void 未压缩的XML也能解析() throws Exception {
        String xml = "<i><d p=\"1,1,25,255\">你好</d></i>";
        List<DanmakuCommentVO> comments = BilibiliDanmakuParser.parseComments(
                xml.getBytes(StandardCharsets.UTF_8), 1);
        assertEquals(1, comments.size());
        assertEquals("你好", comments.get(0).getContent());
        assertEquals(1, comments.get(0).getMode());
    }

    @Test
    void 从bangumiData月份分片里找到B站season() {
        String json = """
                [
                  {
                    "title": "翠星のガルガンティア",
                    "sites": [
                      {"site": "bangumi", "id": "56091"},
                      {"site": "bilibili", "id": "445"}
                    ]
                  },
                  {
                    "title": "其他",
                    "sites": [
                      {"site": "bangumi", "id": "1"},
                      {"site": "bilibili", "id": "999"}
                    ]
                  }
                ]
                """;
        assertEquals("445", BilibiliDanmakuParser.findBilibiliSeasonId(json, 56091));
        assertNull(BilibiliDanmakuParser.findBilibiliSeasonId(json, 2));
    }
}
