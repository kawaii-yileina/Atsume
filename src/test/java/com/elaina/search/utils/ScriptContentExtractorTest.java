package com.elaina.search.utils;
import com.elaina.search.utils.text.ScriptContentExtractor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本内容提取工具测试
 *
 * @author elaina
 */
class ScriptContentExtractorTest {

    @Test
    @DisplayName("提取 ```js 代码块内容")
    void should_extract_fenced_block() {
        String raw = "这是脚本：\n```js\nfunction search(){return {items:[]};}\n```\n以上。";
        assertEquals("function search(){return {items:[]};}", ScriptContentExtractor.extract(raw));
    }

    @Test
    @DisplayName("无代码块时原样返回（去空白）")
    void should_return_raw_when_no_fence() {
        assertEquals("function search(){}", ScriptContentExtractor.extract("  function search(){}  "));
    }

    @Test
    @DisplayName("支持 javascript 语言标记")
    void should_support_javascript_tag() {
        String raw = "```javascript\nvar a = 1;\n```";
        assertTrue(ScriptContentExtractor.extract(raw).contains("var a = 1;"));
    }
}
