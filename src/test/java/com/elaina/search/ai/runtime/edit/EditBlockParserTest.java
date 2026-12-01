package com.elaina.search.ai.runtime.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 编辑块解析测试：标记前后可以有说明和代码块，未闭合的块必须标记为不完整。
 *
 * @author elaina
 */
class EditBlockParserTest {

    @Test
    @DisplayName("解析代码块内的单个编辑块")
    void should_parse_single_block_inside_fence() {
        String raw = """
                修改说明：把 offset 改成按 pageSize 计算。
                ```js
                <<<<<<< SEARCH
                var offset = page;
                =======
                var offset = (page - 1) * opts.filters.pageSize;
                >>>>>>> REPLACE
                ```
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertFalse(result.incomplete());
        assertEquals(1, result.blocks().size());
        assertEquals("var offset = page;", result.blocks().get(0).search());
        assertEquals("var offset = (page - 1) * opts.filters.pageSize;",
                result.blocks().get(0).replace());
    }

    @Test
    @DisplayName("多个编辑块按出现顺序解析，并保留内部换行")
    void should_parse_multiple_blocks_in_order() {
        String raw = """
                <<<<<<< SEARCH
                function a() {
                  return 1;
                }
                =======
                function a() {
                  return 2;
                }
                >>>>>>> REPLACE
                <<<<<<< SEARCH
                function b() { return 3; }
                =======
                function b() { return 4; }
                >>>>>>> REPLACE
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertFalse(result.incomplete());
        assertEquals(2, result.blocks().size());
        assertEquals("function a() {\n  return 1;\n}", result.blocks().get(0).search());
        assertEquals("function b() { return 3; }", result.blocks().get(1).search());
    }

    @Test
    @DisplayName("先剥离推理模型的 think 块再解析")
    void should_strip_think_block() {
        String raw = """
                <think>先看看分页逻辑</think>
                <<<<<<< SEARCH
                page
                =======
                pageNo
                >>>>>>> REPLACE
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertFalse(result.incomplete());
        assertEquals(1, result.blocks().size());
        assertEquals("page", result.blocks().get(0).search());
    }

    @Test
    @DisplayName("缺少结束标记时整份输出标记为不完整，不返回任何可用块")
    void should_mark_incomplete_when_end_missing() {
        String raw = """
                <<<<<<< SEARCH
                a
                =======
                b
                >>>>>>> REPLACE
                <<<<<<< SEARCH
                c
                =======
                d
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertTrue(result.incomplete());
    }

    @Test
    @DisplayName("缺少分隔标记时不会把下一组编辑并进当前块")
    void should_mark_incomplete_when_separator_missing() {
        String raw = """
                <<<<<<< SEARCH
                a
                <<<<<<< SEARCH
                c
                =======
                d
                >>>>>>> REPLACE
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertTrue(result.incomplete());
    }

    @Test
    @DisplayName("空锚点按格式错误处理，避免静默跳过")
    void should_mark_incomplete_when_search_blank() {
        String raw = """
                <<<<<<< SEARCH
                =======
                var a = 1;
                >>>>>>> REPLACE
                """;

        EditBlockParser.ParseResult result = EditBlockParser.parse(raw);

        assertTrue(result.incomplete());
    }

    @Test
    @DisplayName("没有编辑块时返回空列表且不算不完整")
    void should_return_empty_when_no_block() {
        List<String> raws = List.of("这里是完整脚本\n```js\nvar a = 1;\n```", "", "  ");
        for (String raw : raws) {
            EditBlockParser.ParseResult result = EditBlockParser.parse(raw);
            assertFalse(result.incomplete(), raw);
            assertTrue(result.blocks().isEmpty(), raw);
        }
        EditBlockParser.ParseResult nullResult = EditBlockParser.parse(null);
        assertFalse(nullResult.incomplete());
        assertTrue(nullResult.blocks().isEmpty());
    }
}
