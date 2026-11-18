package com.elaina.search.quality;
import com.elaina.search.quality.health.QualityStats;
import com.elaina.search.quality.sanitize.GalleryResultSanitizer;

import java.util.List;

import com.elaina.search.model.GalleryItem;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 插画/图集结果清洗测试：同一作品跨脚本只保留一条
 *
 * @author elaina
 */
class GalleryResultSanitizerTest {

    @Test
    @DisplayName("详情地址相同的跨源条目被合并，非法地址被丢弃")
    void should_dedupe_by_detail_url() {
        GalleryResultSanitizer sanitizer = new GalleryResultSanitizer();
        GalleryItem first = GalleryItem.builder()
                .kind("image").title("作品一")
                .url("https://cdn.example.com/1.jpg")
                .sourceUrl("https://example.com/post/1")
                .sourceName("源甲")
                .build();
        GalleryItem second = GalleryItem.builder()
                .kind("image").title("作品一（重复）")
                .url("https://cdn.example.com/1-2.jpg")
                .sourceUrl("https://www.example.com/post/1/?utm_source=x")
                .sourceName("源乙")
                .build();
        GalleryItem invalid = GalleryItem.builder()
                .kind("image").title("非法")
                .url("ftp://example.com/x.jpg")
                .sourceName("源丙")
                .build();

        QualityStats stats = new QualityStats();
        List<GalleryItem> result = sanitizer.sanitize(List.of(first, second, invalid), stats);

        assertEquals(1, result.size());
        assertEquals("源甲", result.get(0).getSourceName());
        assertEquals(1, stats.getDuplicateRemoved());
        assertEquals(1, stats.getDeadLinkRemoved());
    }
}
