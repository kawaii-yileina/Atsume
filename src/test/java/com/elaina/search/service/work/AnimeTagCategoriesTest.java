package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 标签归类：题材、来源、地区分开，载体标签不进筛选。
 *
 * @author elaina
 */
class AnimeTagCategoriesTest {

    @Test
    @DisplayName("按题材、来源、地区分开，保持原始顺序")
    void should_split_tags_into_three_groups_in_order() {
        AnimeTagCategories.TagGroups groups = AnimeTagCategories.split(
                List.of("TV", "日本", "奇幻", "战斗", "小说改"));

        assertEquals(List.of("奇幻", "战斗"), groups.genres());
        assertEquals(List.of("小说改"), groups.sources());
        assertEquals(List.of("日本"), groups.regions());
    }

    @Test
    @DisplayName("载体标签被丢弃，认不出的标签归到题材")
    void should_drop_carrier_tags_and_treat_unknown_as_genre() {
        AnimeTagCategories.TagGroups groups = AnimeTagCategories.split(
                List.of("WEB", "MV", "悬疑剧", "美国"));

        assertEquals(List.of("悬疑剧"), groups.genres());
        assertTrue(groups.sources().isEmpty());
        assertEquals(List.of("美国"), groups.regions());
    }

    @Test
    @DisplayName("重复标签只保留一次，空值忽略")
    void should_deduplicate_and_ignore_blank_tags() {
        AnimeTagCategories.TagGroups groups = AnimeTagCategories.split(
                List.of("奇幻", "奇幻", " ", "日本", "日本"));

        assertEquals(List.of("奇幻"), groups.genres());
        assertEquals(List.of("日本"), groups.regions());
    }

    @Test
    @DisplayName("没有标签时三组都是空列表，不返回 null")
    void should_return_empty_groups_for_missing_tags() {
        AnimeTagCategories.TagGroups groups = AnimeTagCategories.split(List.of());

        assertTrue(groups.genres().isEmpty());
        assertTrue(groups.sources().isEmpty());
        assertTrue(groups.regions().isEmpty());
    }
}
