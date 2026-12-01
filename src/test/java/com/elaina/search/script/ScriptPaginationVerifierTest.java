package com.elaina.search.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.elaina.search.config.script.ScriptDevLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.pagination.PaginationReport;
import com.elaina.search.script.test.pagination.ScriptPaginationVerifier;
import com.elaina.search.script.test.ScriptTestRunner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 分页自检测试：用离线脚本模拟多页、重复页、缺条、单页、hasNext 说谎和顺序不稳定。
 * 全部在沙箱内执行，不访问外网。
 *
 * @author elaina
 */
class ScriptPaginationVerifierTest {

    private final ScriptProperties properties = new ScriptProperties();

    private final ScriptPaginationVerifier verifier = new ScriptPaginationVerifier(
            new ScriptTestRunner(new GalleryScriptEngine(properties)), ScriptDevLimits.DEFAULT);

    /**
     * 站点每页固定返回 24 条，脚本按调用方给出的每页条数计算偏移。
     * 这是正确的实现，两组每页条数都应通过。
     */
    private static final String CORRECT_SCRIPT = meta("demo") + """
            function search(keyword, page, opts) {
              var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
              var siteSize = 24;
              var total = 60;
              var start = (page - 1) * ps;
              var items = [];
              for (var i = 0; i < siteSize && start + i < total; i++) {
                items.push({
                  title: 'v' + (start + i),
                  url: 'https://example.com/v/' + (start + i)
                });
              }
              return { items: items, hasNext: start + siteSize < total };
            }
            """;

    @Test
    @DisplayName("按调用方每页条数偏移：两组每页条数都通过")
    void should_pass_when_offset_uses_caller_page_size() {
        PaginationReport report = verifier.verify(metaObject(), "demo", CORRECT_SCRIPT, List.of("demo"));
        assertEquals(PaginationReport.Status.PASS, report.status(), report.messages().toString());
        assertFalse(report.traces().isEmpty());
    }

    @Test
    @DisplayName("写死站点每页 24 条：调用方要 20 条时判缺条")
    void should_fail_when_offset_hardcodes_site_page_size() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var start = (page - 1) * 24;
                  var total = 60;
                  var items = [];
                  for (var i = 0; i < 24 && start + i < total; i++) {
                    items.push({ title: 'v' + (start + i), url: 'https://example.com/v/' + (start + i) });
                  }
                  return { items: items, hasNext: start + 24 < total };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.FAIL, report.status());
        assertTrue(report.messages().stream().anyMatch(message -> message.contains("跳过")),
                report.messages().toString());
    }

    @Test
    @DisplayName("把页码当偏移：第 2 页与第 1 页大量重复，判失败并给出应起始条数")
    void should_fail_when_page_two_duplicates_page_one() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
                  var start = (page - 1) * 2;
                  var total = 60;
                  var items = [];
                  for (var i = 0; i < ps && start + i < total; i++) {
                    items.push({ title: 'v' + (start + i), url: 'https://example.com/v/' + (start + i) });
                  }
                  return { items: items, hasNext: true };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.FAIL, report.status());
        assertTrue(report.duplicateCount() >= 2, "重复条数应被记录");
        assertEquals(21, report.expectedStartIndex());
        assertTrue(report.messages().stream().anyMatch(message -> message.contains("第 2 页应从第 21 条开始")));
    }

    @Test
    @DisplayName("第 1 页说还有下一页但第 2 页为空：判 hasNext 说谎")
    void should_fail_when_has_next_lies() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
                  var items = [];
                  if (page === 1) {
                    for (var i = 0; i < 24; i++) {
                      items.push({ title: 'v' + i, url: 'https://example.com/v/' + i });
                    }
                    return { items: items, hasNext: true };
                  }
                  return { items: [], hasNext: false };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.FAIL, report.status());
        assertTrue(report.messages().get(0).contains("第 2 页是空的"));
    }

    @Test
    @DisplayName("第 1 页说有下一页且第 2 页有内容，但 hasNext=false：判失败")
    void should_fail_when_has_next_missing_but_page_two_has_items() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
                  var start = (page - 1) * ps;
                  var items = [];
                  for (var i = 0; i < ps; i++) {
                    items.push({ title: 'v' + (start + i), url: 'https://example.com/v/' + (start + i) });
                  }
                  return { items: items, hasNext: false };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.FAIL, report.status());
        assertTrue(report.messages().get(0).contains("已经到末页"));
    }

    @Test
    @DisplayName("关键词都只有一页：返回 SKIPPED，不误判脚本坏了")
    void should_skip_when_only_one_page() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  if (page > 1) { return { items: [], hasNext: false }; }
                  return { items: [
                    { title: 'a', url: 'https://example.com/v/1' },
                    { title: 'b', url: 'https://example.com/v/2' },
                    { title: 'c', url: 'https://example.com/v/3' }
                  ], hasNext: false };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.SKIPPED, report.status());
        assertTrue(report.traces().stream().anyMatch(trace -> trace.contains("只有一页")));
    }

    @Test
    @DisplayName("页面只有非英文按钮文案时，判定不依赖文案，仍然通过")
    void should_not_depend_on_button_labels() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
                  var start = (page - 1) * ps;
                  var items = [];
                  for (var i = 0; i < 24; i++) {
                    items.push({
                      title: (page === 1 ? '加载更多' : '次へ') + '-' + (start + i),
                      url: 'https://example.com/v/' + (start + i)
                    });
                  }
                  return { items: items, hasNext: start + 24 < 80 };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.PASS, report.status(), report.messages().toString());
    }

    @Test
    @DisplayName("站点每页顺序不稳定时只比较集合，不误杀")
    void should_pass_when_order_is_unstable_but_items_are_new() {
        String script = meta("demo") + """
                function search(keyword, page, opts) {
                  var ps = (opts && opts.filters && opts.filters.pageSize) ? opts.filters.pageSize : 24;
                  var start = (page - 1) * ps;
                  var items = [];
                  for (var i = 23; i >= 0; i--) {
                    items.push({ title: 'v' + (start + i), url: 'https://example.com/v/' + (start + i) });
                  }
                  return { items: items, hasNext: start + 24 < 80 };
                }
                """;
        PaginationReport report = verifier.verify(metaObject(), "demo", script, List.of("demo"));
        assertEquals(PaginationReport.Status.PASS, report.status(), report.messages().toString());
    }

    private static String meta(String name) {
        return """
                /* atsume-script
                {"name":"%s","searchType":"illustration","allowedHosts":["example.com"],
                 "testKeywords":["demo"]}
                */
                """.formatted(name);
    }

    private static ScriptMeta metaObject() {
        ScriptMeta meta = new ScriptMeta();
        meta.setName("demo");
        meta.setSearchType("illustration");
        meta.setAllowedHosts(List.of("example.com"));
        meta.setTestKeywords(List.of("demo"));
        return meta;
    }
}
