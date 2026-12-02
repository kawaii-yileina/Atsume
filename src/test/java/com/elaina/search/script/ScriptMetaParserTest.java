package com.elaina.search.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParseResult;
import com.elaina.search.script.model.ScriptMetaParser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 元数据解析测试：覆盖标准写法、JSDoc 写法、对象型 filters 和错误说明。
 *
 * @author elaina
 */
class ScriptMetaParserTest {

    private static final String BODY = """
            function search(keyword, page, opts) {
              return { items: [] };
            }
            """;

    @Test
    @DisplayName("标准注释块能解析出 name 和 filters")
    void should_parse_standard_block() {
        String content = """
                /* atsume-script
                {"name":"demo","searchType":"illustration","allowedHosts":["example.com"],
                 "filters":["pageSize","sort"]}
                */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertTrue(result.valid());
        assertEquals("demo", result.meta().getName());
        assertEquals(List.of("pageSize", "sort"), result.meta().getFilters());
    }

    @Test
    @DisplayName("JSDoc 加 @ 的写法也能解析")
    void should_parse_javadoc_block() {
        String content = """
                /**
                 * @atsume-script
                 * {
                 *   "name": "demo",
                 *   "searchType": "comic",
                 *   "allowedHosts": ["example.com"]
                 * }
                 */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertTrue(result.valid());
        assertEquals("demo", result.meta().getName());
        assertEquals("comic", result.meta().getSearchType());
    }

    @Test
    @DisplayName("对象型 filters 取 key 归一化为字符串数组")
    void should_normalize_object_filters() {
        String content = """
                /* atsume-script
                {"name":"demo","searchType":"comic","allowedHosts":["example.com"],
                 "filters":[{"key":"pageSize","label":"每页条数"},{"key":"category"}]}
                */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertTrue(result.valid());
        assertEquals(List.of("pageSize", "category"), result.meta().getFilters());
    }

    @Test
    @DisplayName("filters 内容不合法时返回具体原因")
    void should_report_invalid_filter_item() {
        String content = """
                /* atsume-script
                {"name":"demo","searchType":"comic","allowedHosts":["example.com"],
                 "filters":[{"label":"没有 key"}]}
                */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertFalse(result.valid());
        assertTrue(result.errors().get(0).contains("filters"));
        assertFalse(result.errors().get(0).contains("JSON 无法解析"));
    }

    @Test
    @DisplayName("元数据后还有带花括号的说明时只取 JSON 对象")
    void should_stop_at_json_object_end() {
        String content = """
                /**
                 * @atsume-script
                 * {"name":"demo","searchType":"comic","allowedHosts":["example.com"]}
                 * 说明：路径里可能出现 { 和 } 这类占位符。
                 */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertTrue(result.valid());
        assertEquals("demo", result.meta().getName());
    }

    @Test
    @DisplayName("缺少注释块时提示正确写法")
    void should_report_missing_block() {
        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(BODY);

        assertFalse(result.valid());
        assertTrue(result.errors().get(0).contains("atsume-script"));
        assertTrue(result.errors().get(0).contains("name"));
    }

    @Test
    @DisplayName("元数据 JSON 非法时给出解析原因")
    void should_report_invalid_json() {
        String content = """
                /* atsume-script
                {"name":"demo",,}
                */
                """ + BODY;

        ScriptMetaParseResult result = ScriptMetaParser.parseDetailed(content);

        assertFalse(result.valid());
        assertTrue(result.errors().get(0).contains("JSON"));
    }

    @Test
    @DisplayName("parse 兼容旧调用：非法元数据返回 null")
    void should_keep_parse_contract() {
        assertNull(ScriptMetaParser.parse(BODY));
        ScriptMeta meta = ScriptMetaParser.parse("""
                /* atsume-script
                {"name":"demo","searchType":"comic","allowedHosts":["example.com"]}
                */
                """);
        assertNotNull(meta);
        assertEquals("demo", meta.getName());
    }
}
