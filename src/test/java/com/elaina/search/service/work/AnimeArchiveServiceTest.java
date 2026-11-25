package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.elaina.search.config.bangumi.BangumiProperties;
import com.elaina.search.config.discover.DiscoverProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 往季番剧检索：字段解析、集数回退和检索条件。
 *
 * @author elaina
 */
class AnimeArchiveServiceTest {

    private AnimeArchiveService service;

    @BeforeEach
    void setUp() {
        service = new AnimeArchiveService(new DiscoverProperties(), new ScriptProperties(),
                new BangumiEndpointResolver(new BangumiProperties()));
    }

    private JsonNode node(String json) {
        return JsonUtils.readTree(json);
    }

    @Test
    @DisplayName("搜索结果按字段映射为往季条目")
    void should_parse_search_item() {
        AnimeArchiveService.ArchiveItem item = service.parseItem(node("""
                {"id":464376,"name":"負けヒロインが多すぎる！","name_cn":"败犬女主太多了！",
                 "date":"2024-07-13","images":{"large":"http://lain.bgm.tv/pic/cover/l/a.jpg",
                 "common":"http://lain.bgm.tv/pic/cover/c/a.jpg"},
                 "rating":{"score":8.0,"total":29108,"rank":266},
                 "collection":{"doing":7340},"eps":12,"total_episodes":12,
                 "meta_tags":["校园","TV","恋爱","日本","小说改"]}
                """));

        assertEquals(464376, item.bangumiId());
        assertEquals("败犬女主太多了！", item.nameCn());
        assertEquals("負けヒロインが多すぎる！", item.name());
        // 图床统一升级为 https，避免只能出网 https 时被重定向卡住
        assertEquals("https://lain.bgm.tv/pic/cover/l/a.jpg", item.coverUrl());
        assertEquals(8.0, item.score());
        assertEquals(29108, item.rated());
        assertEquals(7340, item.doing());
        assertEquals("2024-07-13", item.airDate());
        assertEquals(12, item.totalEpisodes());
        assertEquals(5, item.tags().size());
    }

    @Test
    @DisplayName("没有中文名时回退原名，缺少评分和封面也能解析")
    void should_fallback_to_original_name() {
        AnimeArchiveService.ArchiveItem item = service.parseItem(node("""
                {"id":1,"name":"Original Name","name_cn":"","date":"1995-04-04",
                 "images":{},"rating":{},"collection":{},"eps":26}
                """));

        assertEquals("Original Name", item.name());
        assertEquals("", item.nameCn());
        assertEquals("", item.coverUrl());
        assertEquals(0, item.score());
        assertEquals(26, item.totalEpisodes());
        assertTrue(item.tags().isEmpty());
    }

    @Test
    @DisplayName("总集数缺失时用已播出集数，都没有时为 0")
    void should_resolve_episodes_with_fallback() {
        assertEquals(24, AnimeArchiveService.resolveEpisodes(node(
                "{\"total_episodes\":24,\"eps\":10}")));
        assertEquals(10, AnimeArchiveService.resolveEpisodes(node(
                "{\"total_episodes\":0,\"eps\":10}")));
        assertEquals(0, AnimeArchiveService.resolveEpisodes(node("{}")));
    }

    @Test
    @DisplayName("缺少 id 或片名的记录直接跳过")
    void should_skip_invalid_subject() {
        assertNull(service.parseItem(node("{\"id\":0,\"name\":\"没有 id\"}")));
        assertNull(service.parseItem(node("{\"id\":9,\"name\":\"\",\"name_cn\":\"\"}")));
    }

    @Test
    @DisplayName("检索条件限定年份区间、动画类型和热度排序")
    void should_build_year_search_body() {
        JsonNode body = JsonUtils.readTree(service.buildSearchBody(2024));

        assertEquals("heat", body.path("sort").asText());
        assertEquals(2, body.path("filter").path("type").get(0).asInt());
        assertEquals(">=2024-01-01", body.path("filter").path("air_date").get(0).asText());
        assertEquals("<2025-01-01", body.path("filter").path("air_date").get(1).asText());
        assertFalse(body.path("filter").path("nsfw").asBoolean());
    }

    @Test
    @DisplayName("片名里的标签和实体清成纯文本")
    void should_clean_title() {
        assertEquals("A & B 第二季", AnimeArchiveService.clean("<b>A &amp; B</b>\n第二季"));
    }
}
