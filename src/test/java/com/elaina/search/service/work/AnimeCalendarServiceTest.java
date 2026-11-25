package com.elaina.search.service.work;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 放送表解析：只覆盖总集数这一处纯逻辑，网络请求不在这里测。
 *
 * @author elaina
 */
class AnimeCalendarServiceTest {

    @Test
    @DisplayName("info 以「12话」开头时解析出 12")
    void should_parse_episodes_from_info() {
        assertEquals(12, AnimeCalendarService.parseTotalEpisodes(
                "12话 / 2026年10月5日 / 有山リョウ"));
    }

    @Test
    @DisplayName("「全24话」也能解析")
    void should_parse_whole_season_prefix() {
        assertEquals(24, AnimeCalendarService.parseTotalEpisodes("全24话 / 2026年10月5日"));
    }

    @Test
    @DisplayName("info 以日期开头或为空时不猜集数")
    void should_return_zero_when_episodes_unknown() {
        assertEquals(0, AnimeCalendarService.parseTotalEpisodes(
                "2026年10月5日 / 猫已巴"));
        assertEquals(0, AnimeCalendarService.parseTotalEpisodes(""));
        assertEquals(0, AnimeCalendarService.parseTotalEpisodes(null));
    }
}
