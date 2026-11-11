package com.elaina.search.model.dto.post;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.MappingBuilder;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

/**
 * BUG-01 回归：LocalDateTime 必须用无偏移量 pattern 序列化。
 * <p>原实现使用 {@code DateFormat.date_time}（要求 OffsetSeconds），写入 ES 时抛
 * UnsupportedTemporalTypeException 并被吞掉，导致索引恒为空。同时锁定索引 mapping
 * 与 DTO 注解一致（BUG-12）。</p>
 *
 * @author elaina
 */
class PostEsDTOMappingTest {

    private static final LocalDateTime SAMPLE_TIME =
            LocalDateTime.of(2026, 9, 12, 14, 45, 49, 123_000_000);

    private MappingElasticsearchConverter converter;

    @BeforeEach
    void setUp() {
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        converter = new MappingElasticsearchConverter(mappingContext);
        converter.afterPropertiesSet();
    }

    @Test
    void localDateTimeSerializesWithOffsetFreePattern() {
        PostEsDTO dto = new PostEsDTO();
        dto.setId(1L);
        dto.setCreateTime(SAMPLE_TIME);
        dto.setUpdateTime(SAMPLE_TIME);

        Document document = Document.create();
        assertThatCode(() -> converter.write(dto, document)).doesNotThrowAnyException();
        assertThat(document.get("createTime")).isEqualTo("2026-09-12T14:45:49.123");
        assertThat(document.get("updateTime")).isEqualTo("2026-09-12T14:45:49.123");
    }

    @Test
    void indexMappingDatePatternMatchesAnnotation() throws Exception {
        MappingBuilder builder = new MappingBuilder(converter);
        String mapping = builder.buildPropertyMapping(PostEsDTO.class);
        assertThat(mapping).contains("uuuu-MM-dd'T'HH:mm:ss.SSS");
        assertThat(mapping).doesNotContain("date_time");
    }
}
