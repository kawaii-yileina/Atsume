package com.elaina.search.model.enums.personal;

import java.util.List;

import com.elaina.search.exception.BusinessException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 「我的」页内容分类：分组规则与参数校验。
 *
 * @author elaina
 */
class ContentCategoryEnumTest {

    @Test
    @DisplayName("空分类表示全部，不合法分类直接报参数错误")
    void should_parse_blank_as_all_and_reject_unknown() {
        assertNull(ContentCategoryEnum.parse(null));
        assertNull(ContentCategoryEnum.parse("  "));
        assertThrows(BusinessException.class, () -> ContentCategoryEnum.parse("unknown"));
    }

    @Test
    @DisplayName("图集分类包含相册、插画和单图")
    void should_group_gallery_types() {
        assertEquals(
                List.of("album", "illustration", "picture"),
                ContentCategoryEnum.GALLERY.getContentTypes());
    }

    @Test
    @DisplayName("已知类型清单覆盖除「其他」外的所有分类")
    void should_cover_all_known_types() {
        for (ContentCategoryEnum category : ContentCategoryEnum.values()) {
            if (category == ContentCategoryEnum.OTHER) {
                continue;
            }
            assertTrue(
                    ContentCategoryEnum.KNOWN_CONTENT_TYPES.containsAll(category.getContentTypes()),
                    "已知类型清单漏了分类: " + category.getValue());
        }
        assertTrue(ContentCategoryEnum.OTHER.getContentTypes().isEmpty());
    }
}
