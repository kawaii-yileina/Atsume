package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.config.bangumi.BangumiProperties;
import com.elaina.search.config.search.AnimeProperties;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.vo.animeVO.AnimeCharacterVO;
import com.elaina.search.model.vo.animeVO.AnimeCommentPageVO;
import com.elaina.search.model.vo.animeVO.AnimeTagVO;
import com.elaina.search.utils.http.BangumiEndpointResolver;
import com.elaina.search.utils.text.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 详情页补充数据：标签计数、评分分布、吐槽分页与角色解析。
 *
 * @author elaina
 */
class AnimeMetadataServiceTest {

    private AnimeMetadataService service;

    @BeforeEach
    void setUp() {
        service = new AnimeMetadataService(new AnimeProperties(), new ScriptProperties(),
                new BangumiEndpointResolver(new BangumiProperties()), new AtsumeCacheManager());
    }

    private JsonNode node(String json) {
        return JsonUtils.readTree(json);
    }

    @Test
    @DisplayName("标签保留人数并按接口顺序截到 30 个")
    void should_parse_tag_stats_with_counts() {
        JsonNode tags = node("""
                [{"name":"恋爱","count":7996},{"name":"校园","count":7366},
                 {"name":"","count":10},{"name":"青春","count":5192}]
                """);

        List<AnimeTagVO> stats = service.parseTagStats(tags);

        assertEquals(3, stats.size());
        assertEquals("恋爱", stats.get(0).getName());
        assertEquals(7996, stats.get(0).getCount());
        assertEquals("青春", stats.get(2).getName());
    }

    @Test
    @DisplayName("标签超过 30 个时只取前 30 个")
    void should_cap_tag_stats() {
        StringBuilder json = new StringBuilder("[");
        for (int index = 1; index <= 40; index++) {
            if (index > 1) {
                json.append(',');
            }
            json.append("{\"name\":\"标签").append(index).append("\",\"count\":")
                    .append(100 - index).append('}');
        }
        json.append(']');

        assertEquals(30, service.parseTagStats(node(json.toString())).size());
    }

    @Test
    @DisplayName("评分人数固定 10 项，缺失分数补 0")
    void should_parse_rating_counts() {
        List<Integer> counts = AnimeMetadataService.parseRatingCounts(
                node("{\"1\":79,\"8\":12926,\"10\":2376}"));

        assertEquals(10, counts.size());
        assertEquals(79, counts.get(0));
        assertEquals(12926, counts.get(7));
        assertEquals(2376, counts.get(9));
        assertEquals(0, counts.get(4));
    }

    @Test
    @DisplayName("吐槽分页按偏移返回总数和是否还有更多")
    void should_parse_comment_page() {
        AnimeCommentPageVO page = service.parseComments(node("""
                {"total":7419,"data":[
                  {"id":55333543,"user":{"nickname":"出生东西","avatar":{"small":"http://lain.bgm.tv/r/100/a.jpg"}},
                   "rate":8,"comment":"<b>很好看</b>\\n第二季呢","updatedAt":1795300185},
                  {"id":55333544,"user":{"nickname":"另一个人"},"rate":7,
                   "comment":"   ","updatedAt":1795300186}
                ]}
                """), 40, 20);

        assertEquals(7419, page.getTotal());
        assertEquals(40, page.getOffset());
        assertEquals(20, page.getLimit());
        assertTrue(page.isHasMore());
        assertEquals(1, page.getItems().size());
        assertEquals(55333543, page.getItems().get(0).getId());
        assertEquals("出生东西", page.getItems().get(0).getUserName());
        assertEquals("很好看 第二季呢", page.getItems().get(0).getComment());
        // 头像统一升级为 https，避免只能出网 https 时被重定向
        assertEquals("https://lain.bgm.tv/r/100/a.jpg", page.getItems().get(0).getAvatarUrl());
    }

    @Test
    @DisplayName("最后一页没有更多，空评论被跳过")
    void should_mark_last_comment_page() {
        AnimeCommentPageVO page = service.parseComments(node("""
                {"total":3,"data":[{"id":1,"user":{"nickname":"A"},"rate":8,"comment":"不错"}]}
                """), 2, 1);

        assertFalse(page.isHasMore());
        assertEquals(1, page.getItems().size());
    }

    @Test
    @DisplayName("吐槽里的 HTML 实体和标签被清成纯文本")
    void should_unescape_comment_html() {
        AnimeCommentPageVO page = service.parseComments(node("""
                {"total":1,"data":[{"id":9,"user":{"nickname":"A"},"rate":6,
                 "comment":"星战版(&#34;异世界&#34;) &amp; <b>标签</b>","updatedAt":1}]}
                """), 0, 20);

        assertEquals("星战版(\"异世界\") & 标签", page.getItems().get(0).getComment());
    }

    @Test
    @DisplayName("标签搜索只提交 filter.tag，不把标签当关键字")
    void should_build_tag_search_body() {
        Map<String, Object> tagBody = AnimeMetadataService.buildSearchBody("", List.of("萝莉"));
        assertFalse(tagBody.containsKey("keyword"));
        @SuppressWarnings("unchecked")
        Map<String, Object> tagFilter = (Map<String, Object>) tagBody.get("filter");
        assertEquals(List.of("萝莉"), tagFilter.get("tag"));
        assertEquals(List.of(2), tagFilter.get("type"));

        Map<String, Object> keywordBody = AnimeMetadataService.buildSearchBody(
                "葬送的芙莉莲", List.of());
        assertEquals("葬送的芙莉莲", keywordBody.get("keyword"));
        @SuppressWarnings("unchecked")
        Map<String, Object> keywordFilter = (Map<String, Object>) keywordBody.get("filter");
        assertFalse(keywordFilter.containsKey("tag"));
    }

    @Test
    @DisplayName("角色解析保留关系、头像和声优，缺少 id 或名字的跳过")
    void should_parse_characters() {
        List<AnimeCharacterVO> characters = service.toCharacterList(node("""
                [{"id":111328,"name":"八奈見杏菜","relation":"主角",
                  "images":{"medium":"http://lain.bgm.tv/pic/crt/m/a.jpg","grid":"http://lain.bgm.tv/pic/crt/g/a.jpg"},
                  "actors":[{"name":"遠野ひかる"},{"name":"另一位"}]},
                 {"id":0,"name":"没有 id"},
                 {"id":9,"name":"","relation":"配角"}]
                """));

        assertEquals(1, characters.size());
        AnimeCharacterVO character = characters.get(0);
        assertEquals(111328, character.getId());
        assertEquals("八奈見杏菜", character.getName());
        assertEquals("主角", character.getRelation());
        assertEquals("遠野ひかる", character.getActorName());
        assertEquals("https://lain.bgm.tv/pic/crt/g/a.jpg", character.getAvatarUrl());
    }
}
