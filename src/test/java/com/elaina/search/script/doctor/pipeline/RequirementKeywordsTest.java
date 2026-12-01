package com.elaina.search.script.doctor.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 需求关键词提取测试。
 *
 * @author elaina
 */
class RequirementKeywordsTest {

    @Test
    @DisplayName("只提取引号里的短关键词，最多三个")
    void should_extract_quoted_keywords() {
        List<String> keywords = RequirementKeywords.extract(
                "请搜索“丝袜”和「美腿」，不要用 girl；另外 \"cosplay\" 也可以。\"多余的\"\"第四个\"");

        assertEquals(List.of("丝袜", "美腿", "cosplay"), keywords);
    }

    @Test
    @DisplayName("没有引号或需求为空时返回空列表")
    void should_return_empty_without_quotes() {
        assertTrue(RequirementKeywords.extract(null).isEmpty());
        assertTrue(RequirementKeywords.extract("一个综合图集站").isEmpty());
    }
}
