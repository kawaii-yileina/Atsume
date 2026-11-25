package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 影视最近更新解析：父分类过滤、字段清洗与缺失值处理。
 *
 * @author elaina
 */
class DramaUpdateServiceTest {

    private JsonNode row(String json) {
        return JsonUtils.readTree(json);
    }

    @Test
    @DisplayName("电影和连续剧按父分类保留，字段完整")
    void should_parse_movie_and_series() {
        DramaUpdateService.DramaItem movie = DramaUpdateService.parseItem(row("""
                {"vod_id":101,"vod_name":"最近上线的电影","vod_sub":"The Movie",
                 "vod_pic":"https://pic/movie.jpg","type_id_1":1,"type_name":"动作片",
                 "vod_remarks":"HD国语","vod_year":"2026","vod_area":"大陆",
                 "vod_time":"2026-11-22 10:20:19"}
                """));
        DramaUpdateService.DramaItem series = DramaUpdateService.parseItem(row("""
                {"vod_id":202,"vod_name":"连载中的剧","type_id_1":2,"type_name":"国产剧",
                 "vod_remarks":"更新至第12集","vod_year":"2026","vod_area":"大陆",
                 "vod_time":"2026-11-22 09:10:00"}
                """));

        assertEquals(101, movie.vodId());
        assertEquals("movie", movie.category());
        assertEquals("HD国语", movie.remarks());
        assertEquals("2026-11-22 10:20:19", movie.updatedAt());
        assertEquals("series", series.category());
        assertEquals("更新至第12集", series.remarks());
    }

    @Test
    @DisplayName("动漫和综艺按父分类排除，不会混进影视")
    void should_skip_anime_and_variety() {
        assertNull(DramaUpdateService.parseItem(row("""
                {"vod_id":301,"vod_name":"某部动漫","type_id_1":4,"type_name":"国产动漫"}
                """)));
        assertNull(DramaUpdateService.parseItem(row("""
                {"vod_id":302,"vod_name":"某档综艺","type_id_1":3,"type_name":"大陆综艺"}
                """)));
    }

    @Test
    @DisplayName("缺少 id 或片名时跳过，缺字段时回退为空串")
    void should_skip_invalid_rows_and_tolerate_missing_fields() {
        assertNull(DramaUpdateService.parseItem(row("""
                {"vod_id":0,"vod_name":"没有 id","type_id_1":1}
                """)));
        assertNull(DramaUpdateService.parseItem(row("""
                {"vod_id":401,"vod_name":"","type_id_1":1}
                """)));

        DramaUpdateService.DramaItem item = DramaUpdateService.parseItem(row("""
                {"vod_id":402,"vod_name":"只有基础字段","type_id_1":2}
                """));
        assertEquals("series", item.category());
        assertEquals("", item.remarks());
        assertEquals("", item.year());
        assertEquals("", item.area());
        assertEquals("", item.updatedAt());
    }

    @Test
    @DisplayName("片名里的 HTML 标签和实体被清洗成纯文本")
    void should_clean_html_from_title() {
        assertEquals("A & B 第二季", DramaUpdateService.clean("<b>A &amp; B</b>\n第二季"));
    }
}
