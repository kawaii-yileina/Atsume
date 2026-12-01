package com.elaina.search.script.doctor.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 站点画像解析与渲染测试：保证模型输出被收敛成固定字段，并且长度可控。
 *
 * @author elaina
 */
class SiteProfileParserTest {

    @Test
    @DisplayName("带代码块围栏的 JSON 也能解析，缺失字段收敛为未确认")
    void should_parse_fenced_json_and_fill_missing_fields() {
        String raw = """
                这是探查结论：
                ```json
                {"siteName":"示例站","baseUrl":"https://example.com","listPageUrl":"https://example.com/list?q=x"}
                ```
                """;

        SiteProfile profile = SiteProfileParser.parse(raw);

        assertEquals("示例站", profile.siteName());
        assertEquals("https://example.com/list?q=x", profile.listPageUrl());
        assertEquals(SiteProfile.UNCONFIRMED, profile.apiEndpoint());
        assertTrue(profile.hasEvidence());
    }

    @Test
    @DisplayName("已验证的搜索入口原样进入画像")
    void should_keep_verified_search_entry() {
        String raw = """
                {"siteName":"示例站","baseUrl":"https://example.com",
                 "searchEntry":"https://example.com/search/?q=关键词"}
                """;

        SiteProfile profile = SiteProfileParser.parse(raw);

        assertEquals("https://example.com/search/?q=关键词", profile.searchEntry());
    }

    @Test
    @DisplayName("详情页图片来源与图片域名原样进入画像")
    void should_keep_detail_image_sources() {
        String raw = """
                {"siteName":"示例站","baseUrl":"https://example.com",
                 "detailImageSource":"内嵌 JSON script.mrc-data 27 张；正文图片 article 0 张",
                 "imageHosts":"66843.gyujmnb.net,media.example.com"}
                """;

        SiteProfile profile = SiteProfileParser.parse(raw);

        assertEquals("内嵌 JSON script.mrc-data 27 张；正文图片 article 0 张",
                profile.detailImageSource());
        assertEquals("66843.gyujmnb.net,media.example.com", profile.imageHosts());
        String text = profile.toPromptText(2_000);
        assertTrue(text.contains("详情页图片来源"), text);
        assertTrue(text.contains("图片域名"), text);
    }

    @Test
    @DisplayName("字符串内部抄进页面原文的双引号会被转义后正常解析")
    void should_repair_unescaped_quotes_inside_string() {
        String raw = """
                {"siteName":"恋足","baseUrl":"https://lianzu11.com/",
                 "detailPagePattern":"未确认（条目表现为「分类名 + 标题 + 进入"标题"」形式）"}
                """;

        SiteProfile profile = SiteProfileParser.parse(raw);

        assertEquals("恋足", profile.siteName());
        assertTrue(profile.detailPagePattern().contains("进入\"标题\""),
                profile.detailPagePattern());
    }

    @Test
    @DisplayName("没有任何可验证事实时拒绝半成品画像")
    void should_reject_profile_without_evidence() {
        assertThrows(IllegalArgumentException.class,
                () -> SiteProfileParser.parse("{\"siteName\":\"\",\"baseUrl\":\"\"}"));
    }

    @Test
    @DisplayName("不是 JSON 对象时明确失败")
    void should_reject_non_json_output() {
        assertThrows(IllegalArgumentException.class,
                () -> SiteProfileParser.parse("我只看到了一些页面，没有结论"));
    }

    @Test
    @DisplayName("画像渲染限制单字段长度，避免重新膨胀")
    void should_abbreviate_each_field() {
        SiteProfile profile = new SiteProfile("示例站", "https://example.com",
                SiteProfile.UNCONFIRMED, "a".repeat(5_000),
                "", "", "", "", "", "", "", "", "");

        String text = profile.toPromptText(1_000);

        assertTrue(text.length() <= 1_000, "画像长度必须不超过上限，实际=" + text.length());
        assertTrue(text.contains("列表页"));
        assertFalse(text.contains("a".repeat(500)));
    }
}
