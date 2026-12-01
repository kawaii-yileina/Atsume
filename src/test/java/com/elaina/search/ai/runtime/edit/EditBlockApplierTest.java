package com.elaina.search.ai.runtime.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 编辑块应用测试：锚点必须唯一命中，缩进与行尾空白可以容忍，失败要给出可读原因。
 *
 * @author elaina
 */
class EditBlockApplierTest {

    private static final String SCRIPT = """
            function search(keyword, page, opts) {
              var offset = page;
              var url = 'https://example.com/api?offset=' + offset;
              return { items: [] };
            }
            """;

    @Test
    @DisplayName("精确匹配的编辑直接替换")
    void should_apply_exact_block() {
        EditApplyResult result = EditBlockApplier.apply(SCRIPT, List.of(
                new EditBlock("var offset = page;", "var offset = (page - 1) * opts.filters.pageSize;")));

        assertTrue(result.success(), result.failureReason());
        assertEquals(1, result.appliedCount());
        assertTrue(result.content().contains("var offset = (page - 1) * opts.filters.pageSize;"));
    }

    @Test
    @DisplayName("锚点找不到时失败，并说明是第几组")
    void should_fail_when_anchor_missing() {
        EditApplyResult result = EditBlockApplier.apply(SCRIPT, List.of(
                new EditBlock("var offset = pageNo;", "var offset = page;")));

        assertFalse(result.success());
        assertTrue(result.failureReason().contains("第 1 组"), result.failureReason());
        assertTrue(result.failureReason().contains("SEARCH 片段"), result.failureReason());
        assertEquals(SCRIPT.replace("\r\n", "\n"), result.content());
    }

    @Test
    @DisplayName("锚点命中多处时拒绝应用，不猜位置")
    void should_reject_ambiguous_anchor() {
        String script = "var a = 1;\nvar b = 2;\nvar a = 3;\n";

        EditApplyResult result = EditBlockApplier.apply(script, List.of(
                new EditBlock("var a =", "var c =")));

        assertFalse(result.success());
        assertTrue(result.failureReason().contains("出现 2 次"), result.failureReason());
    }

    @Test
    @DisplayName("脚本使用 CRLF 时也能与 LF 编辑块匹配")
    void should_tolerate_crlf_script() {
        String script = "function search() {\r\n  return 1;\r\n}\r\n";

        EditApplyResult result = EditBlockApplier.apply(script, List.of(
                new EditBlock("return 1;", "return 2;")));

        assertTrue(result.success(), result.failureReason());
        assertTrue(result.content().contains("return 2;"));
    }

    @Test
    @DisplayName("编辑块缺少缩进时按原位缩进重排")
    void should_adopt_indentation_when_block_is_flat() {
        String script = """
                function search(keyword, page) {
                  if (page > 1) {
                    return null;
                  }
                }
                """;
        String search = """
                if (page > 1) {
                return null;
                }""";
        String replace = """
                if (page > 1) {
                return parsed;
                }""";

        EditApplyResult result = EditBlockApplier.apply(script, List.of(
                new EditBlock(search, replace)));

        assertTrue(result.success(), result.failureReason());
        assertTrue(result.content().contains("  return parsed;"), result.content());
        assertTrue(result.content().contains("  if (page > 1) {"), result.content());
    }

    @Test
    @DisplayName("多组编辑依次应用，后一组可以命中前一组产生的新代码")
    void should_apply_blocks_sequentially() {
        EditApplyResult result = EditBlockApplier.apply(SCRIPT, List.of(
                new EditBlock("var offset = page;", "var offset = page - 1;"),
                new EditBlock("var offset = page - 1;", "var offset = Math.max(page - 1, 0);")));

        assertTrue(result.success(), result.failureReason());
        assertEquals(2, result.appliedCount());
        assertTrue(result.content().contains("var offset = Math.max(page - 1, 0);"));
    }

    @Test
    @DisplayName("忽略行尾空白匹配时保留模型给出的缩进，不重排")
    void should_keep_model_indentation_when_matching_ignoring_trailing_space() {
        String script = "function search() {\n  var a = 1;  \n  return a;\n}\n";

        EditApplyResult result = EditBlockApplier.apply(script, List.of(
                new EditBlock("  var a = 1;\n  return a;", "  var a = 2;\n    return a * 2;")));

        assertTrue(result.success(), result.failureReason());
        assertTrue(result.content().contains("    return a * 2;"), result.content());
    }

    @Test
    @DisplayName("原文使用 CRLF 时成功结果保持 CRLF")
    void should_keep_crlf_after_success() {
        String script = "function search() {\r\n  return 1;\r\n}\r\n";

        EditApplyResult result = EditBlockApplier.apply(script, List.of(
                new EditBlock("return 1;", "return 2;")));

        assertTrue(result.success(), result.failureReason());
        assertTrue(result.content().contains("return 2;\r\n"), result.content());
        assertFalse(result.content().replace("\r\n", "").contains("\n"), result.content());
    }

    @Test
    @DisplayName("空编辑块列表与原样编辑都按失败处理，修正结果不会被当成成功")
    void should_reject_empty_and_noop_blocks() {
        EditApplyResult empty = EditBlockApplier.apply(SCRIPT, List.of());
        assertFalse(empty.success());
        assertEquals(SCRIPT.replace("\r\n", "\n"), empty.content());

        EditApplyResult noop = EditBlockApplier.apply(SCRIPT,
                List.of(new EditBlock("var offset = page;", "var offset = page;")));
        assertFalse(noop.success());
        assertTrue(noop.failureReason().contains("没有产生任何改动"), noop.failureReason());
        assertEquals(0, noop.appliedCount());
        assertEquals(SCRIPT.replace("\r\n", "\n"), noop.content());
    }
}
