package com.elaina.search.model.enums.personal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 收藏状态解析：大小写、空白和非法值都要有确定行为。
 *
 * @author elaina
 */
class FavoriteStatusEnumTest {

    @Test
    @DisplayName("标准值可以互相转换")
    void should_parse_known_values() {
        assertEquals(FavoriteStatusEnum.WISH, FavoriteStatusEnum.getEnumByValue("wish"));
        assertEquals(FavoriteStatusEnum.WATCHING, FavoriteStatusEnum.getEnumByValue("watching"));
        assertEquals(FavoriteStatusEnum.WATCHED, FavoriteStatusEnum.getEnumByValue("watched"));
        assertEquals(FavoriteStatusEnum.WATCHED, FavoriteStatusEnum.getEnumByValue(" WATCHED "));
    }

    @Test
    @DisplayName("未知值返回 null，resolve 回落想看")
    void should_fallback_to_wish() {
        assertNull(FavoriteStatusEnum.getEnumByValue(null));
        assertNull(FavoriteStatusEnum.getEnumByValue(""));
        assertNull(FavoriteStatusEnum.getEnumByValue("done"));
        assertEquals("wish", FavoriteStatusEnum.resolve(null));
        assertEquals("wish", FavoriteStatusEnum.resolve("unknown"));
        assertEquals("watching", FavoriteStatusEnum.resolve("watching"));
    }
}
