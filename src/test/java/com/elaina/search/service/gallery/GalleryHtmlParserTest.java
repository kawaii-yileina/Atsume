package com.elaina.search.service.gallery;

import java.util.List;

import com.elaina.search.model.vo.content.GalleryDetailVO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 图集详情解析器测试：规则全部来自 cosplaytele.com 实证（iframe 视频在前、img 按上传顺序）
 *
 * @author elaina
 */
class GalleryHtmlParserTest {

    @Test
    @DisplayName("WordPress 媒体解析：iframe(视频)在最前，img 按上传顺序，非 uploads 图片被排除")
    void should_parse_wordpress_media_in_order() {
        String html = """
                <p>前言 <img src="https://cosplaytele.com/wp-content/plugins/smilies/x.png"/></p>
                <iframe src="https://cossora.stream/embed/546ae8a6-146c-45be" allowfullscreen></iframe>
                <img loading="lazy" src="https://cosplaytele.com/wp-content/uploads/2026/03/Machi-1_result.webp"/>
                <img src="/wp-content/uploads/2026/03/Machi-2_result.webp"/>
                <img src="data:image/gif;base64,xxx"/>
                <img src="https://cosplaytele.com/wp-content/uploads/2026/03/Machi-3_result.webp"/>
                """;
        List<GalleryDetailVO.MediaItem> items = GalleryHtmlParser.parseWordPressMedia(html);
        // 相对路径懒加载图与 data URI 被跳过，装饰图被排除，顺序 = 文档顺序：iframe → Machi-1 → Machi-3
        assertEquals(3, items.size());
        assertEquals("video", items.get(0).getType());
        assertEquals("https://cossora.stream/embed/546ae8a6-146c-45be", items.get(0).getUrl());
        assertEquals("image", items.get(1).getType());
        assertEquals("https://cosplaytele.com/wp-content/uploads/2026/03/Machi-1_result.webp", items.get(1).getUrl());
        assertEquals("https://cosplaytele.com/wp-content/uploads/2026/03/Machi-3_result.webp", items.get(2).getUrl());
    }

    @Test
    @DisplayName("slug 提取：取路径最后一段")
    void should_extract_slug() {
        assertEquals("onsen-2", GalleryHtmlParser.extractSlug("https://cosplaytele.com/onsen-2/"));
        assertEquals("onsen-2", GalleryHtmlParser.extractSlug("https://cosplaytele.com/onsen-2"));
    }

    @Test
    @DisplayName("slug 提取：去掉站点自定义 .html 后缀（4khd 等非标准固定链接）")
    void should_extract_slug_without_html_suffix() {
        assertEquals("shiro-sakasaka",
                GalleryHtmlParser.extractSlug("https://www.4khd.com/content/08/shiro-sakasaka.html"));
    }

    @Test
    @DisplayName("通用媒体解析：过滤占位/图标/头像，兼容懒加载属性，iframe 视为视频")
    void should_parse_generic_media() {
        String html = """
                <img src="https://cdn.example.com/logo.svg"/>
                <img data-src="https://cdn.example.com/photo-1.webp"/>
                <img src="data:image/gif;base64,xxx"/>
                <iframe src="https://player.example.com/embed/1"></iframe>
                <img src="https://cdn.example.com/avatar.png"/>
                <img data-lazy-src="https://cdn.example.com/photo-1.webp"/>
                """;
        List<GalleryDetailVO.MediaItem> items = GalleryHtmlParser.parseGenericMedia(html);
        assertEquals(2, items.size());
        assertEquals("image", items.get(0).getType());
        assertEquals("https://cdn.example.com/photo-1.webp", items.get(0).getUrl());
        assertEquals("video", items.get(1).getType());
        assertEquals("https://player.example.com/embed/1", items.get(1).getUrl());
    }

    @Test
    @DisplayName("非法地址抛参数异常")
    void should_reject_invalid_url() {
        assertThrows(Exception.class, () -> GalleryHtmlParser.extractSlug("http://@@bad"));
    }
}
