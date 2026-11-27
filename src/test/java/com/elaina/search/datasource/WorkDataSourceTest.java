package com.elaina.search.datasource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.work.WorkDataSource;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.store.FileScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 作品数据源行为基线：合并、分页总数、失败隔离、来源筛选与字段归一。
 *
 * @author elaina
 */
class WorkDataSourceTest {

    @TempDir
    Path tempDir;

    private ScriptRegistry registry(String... scripts) throws Exception {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        for (int i = 0; i < scripts.length; i++) {
            Files.writeString(tempDir.resolve("s" + i + ".js"), scripts[i], StandardCharsets.UTF_8);
        }
        ScriptRegistry registry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new FileScriptStore(properties)), null);
        registry.load();
        return registry;
    }

    private WorkDataSource dataSource(ScriptRegistry registry) {
        return new WorkDataSource("novel", registry, 3, 10);
    }

    private String meta(String name, String displayName, String extra) {
        return "/* atsume-script\n{\"name\":\"" + name + "\",\"searchType\":\"novel\","
                + "\"displayName\":\"" + displayName + "\",\"allowedHosts\":[\"example.com\"]"
                + extra + "}\n*/";
    }

    private String script(String name, String displayName, String body, String extra) {
        return meta(name, displayName, extra) + "\n" + body;
    }

    @Test
    @DisplayName("多脚本交错合并，total 使用脚本返回的真实总数")
    void should_interleave_and_use_reported_total() throws Exception {
        String alpha = script("alpha", "来源A", """
                function search(k, p, o) {
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ title: 'A' + p + '-' + i, detailUrl: 'https://example.com/a/' + i,
                      totalUnits: i + 1, latestUnit: '第' + (i + 1) + '章' });
                  }
                  return { items: items, total: 100 };
                }
                """, "");
        String beta = script("beta", "来源B", """
                function search(k, p, o) {
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ title: 'B' + p + '-' + i, detailUrl: 'https://example.com/b/' + i });
                  }
                  return { items: items };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(alpha, beta));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);

        assertEquals(10, page.getRecords().size());
        assertEquals(100, page.getTotal());
        long fromA = page.getRecords().stream().filter(item -> "来源A".equals(item.getSourceName())).count();
        long fromB = page.getRecords().stream().filter(item -> "来源B".equals(item.getSourceName())).count();
        assertEquals(5, fromA);
        assertEquals(5, fromB);
        assertEquals("A1-0", page.getRecords().get(0).getTitle());
        assertEquals("B1-0", page.getRecords().get(1).getTitle());
    }

    @Test
    @DisplayName("totalPages 与 hasNext 参与总数推算")
    void should_derive_total_from_total_pages_and_has_next() throws Exception {
        String pages = script("pages", "分页源", """
                function search(k, p, o) {
                  return { items: [ { title: 'T', detailUrl: 'https://example.com/t' } ], totalPages: 3 };
                }
                """, "");
        WorkDataSource viaPages = dataSource(registry(pages));
        assertEquals(30, viaPages.doSearch("x", 1, 10).getTotal());

        String last = script("last", "末页源", """
                function search(k, p, o) {
                  if (p === 2) {
                    return { items: [
                      { title: 'L1', detailUrl: 'https://example.com/l1' },
                      { title: 'L2', detailUrl: 'https://example.com/l2' }
                    ], hasNext: false };
                  }
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ title: 'P' + i, detailUrl: 'https://example.com/p' + i });
                  }
                  return { items: items, hasNext: true };
                }
                """, "");
        WorkDataSource viaLast = dataSource(registry(last));
        assertEquals(12, viaLast.doSearch("x", 2, 10).getTotal());
    }

    @Test
    @DisplayName("无分页元信息时按当前页启发式估算总数")
    void should_estimate_total_without_metadata() throws Exception {
        String plain = script("plain", "普通源", """
                function search(k, p, o) {
                  return { items: [
                    { title: 'P1', detailUrl: 'https://example.com/p1' },
                    { title: 'P2', detailUrl: 'https://example.com/p2' }
                  ] };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(plain));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);

        assertEquals(2, page.getRecords().size());
        assertEquals(2, page.getTotal());
    }

    @Test
    @DisplayName("同名作品跨来源合并为一个条目并保留多个来源")
    void should_group_same_title_across_scripts() throws Exception {
        String first = script("g1", "来源一", """
                function search(k, p, o) {
                  return { items: [ { title: '同名 作品', detailUrl: 'https://example.com/g1',
                    cover: 'https://example.com/c1.jpg', totalUnits: 5 } ] };
                }
                """, "");
        String second = script("g2", "来源二", """
                function search(k, p, o) {
                  return { items: [ { title: '同名作品', detailUrl: 'https://example.com/g2',
                    coverUrl: 'https://example.com/c2.jpg', totalUnits: 8, latestUnit: '第8章' } ] };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(first, second));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);

        assertEquals(1, page.getRecords().size());
        WorkItem item = page.getRecords().get(0);
        assertEquals(2, item.getSources().size());
        assertEquals(8L, item.getTotalUnits());
        assertEquals("第8章", item.getLatestUnit());
        assertEquals("https://example.com/c1.jpg", item.getCoverUrl());
    }

    @Test
    @DisplayName("来源筛选只请求选中的脚本")
    void should_filter_by_selected_sources() throws Exception {
        String alpha = script("alpha", "来源A", """
                function search(k, p, o) {
                  return { items: [ { title: 'A', detailUrl: 'https://example.com/a' } ] };
                }
                """, "");
        String beta = script("beta", "来源B", """
                function search(k, p, o) {
                  return { items: [ { title: 'B', detailUrl: 'https://example.com/b' } ] };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(alpha, beta));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10, SearchContext.empty(),
                List.of("beta"), null);

        assertEquals(1, page.getRecords().size());
        assertEquals("B", page.getRecords().get(0).getTitle());
    }

    @Test
    @DisplayName("筛选条件原样透传到脚本的 opts.filters，并附带每脚本页大小")
    void should_pass_filters_to_script() throws Exception {
        String echo = script("echo", "回显源", """
                function search(k, p, o) {
                  return { items: [ { title: 'F:' + JSON.stringify(o.filters),
                    detailUrl: 'https://example.com/f' } ] };
                }
                """, ",\"filters\":[\"tagsInclude\"]");
        WorkDataSource dataSource = dataSource(registry(echo));
        SearchFilters filters = new SearchFilters();
        filters.setTagsInclude(List.of("tagx"));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10, SearchContext.empty(), null, filters);

        String title = page.getRecords().get(0).getTitle();
        assertTrue(title.contains("\"tagsInclude\":[\"tagx\"]"), title);
        assertTrue(title.contains("\"pageSize\":10"), title);
    }

    @Test
    @DisplayName("脚本连续失败达到阈值后进入冷却并跳过该脚本")
    void should_skip_script_in_cooldown_after_failures() throws Exception {
        String good = script("good", "正常源", """
                function search(k, p, o) {
                  return { items: [ { title: 'OK', detailUrl: 'https://example.com/ok' } ] };
                }
                """, "");
        String broken = script("broken", "故障源", """
                function search(k, p, o) { throw new Error('boom'); }
                """, "");
        ScriptRegistry registry = registry(good, broken);
        WorkDataSource dataSource = new WorkDataSource("novel", registry, 2, 10);

        for (int i = 0; i < 3; i++) {
            IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);
            assertEquals(1, page.getRecords().size());
        }

        assertEquals(2, registry.failureCount("broken"));
    }

    @Test
    @DisplayName("白名单外的地址、非法协议和空标题条目会被丢弃")
    void should_drop_invalid_items() throws Exception {
        String mixed = script("mixed", "混合源", """
                function search(k, p, o) {
                  return { items: [
                    { title: 'ok', detailUrl: 'https://example.com/ok' },
                    { title: 'evil', detailUrl: 'https://evil.example.net/x' },
                    { title: 'js', detailUrl: 'javascript:alert(1)' },
                    { title: ' ', detailUrl: 'https://example.com/blank' }
                  ] };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(mixed));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);

        assertEquals(1, page.getRecords().size());
        assertEquals("https://example.com/ok", page.getRecords().get(0).getDetailUrl());
    }

    @Test
    @DisplayName("字段别名与 contentType 归一：cover/summary 映射，缺省类型回退到数据源类型")
    void should_normalize_aliases_and_content_type() throws Exception {
        String aliases = script("alias", "别名源", """
                function search(k, p, o) {
                  return { items: [
                    { title: 'N1', url: 'https://example.com/n1', cover: 'https://example.com/cover.jpg',
                      summary: '简介', year: '2024', contentType: 'NOVEL' },
                    { title: 'N2', sourceUrl: 'https://example.com/n2', thumbUrl: 'https://example.com/thumb.jpg' }
                  ] };
                }
                """, "");
        WorkDataSource dataSource = dataSource(registry(aliases));

        IPage<WorkItem> page = dataSource.doSearch("x", 1, 10);

        WorkItem first = page.getRecords().get(0);
        assertEquals("novel", first.getContentType());
        assertEquals("https://example.com/cover.jpg", first.getCoverUrl());
        assertEquals("简介", first.getDescription());
        assertEquals(2024, first.getYear());
        WorkItem second = page.getRecords().get(1);
        assertEquals("novel", second.getContentType());
        assertEquals("https://example.com/n2", second.getDetailUrl());
        assertEquals("https://example.com/thumb.jpg", second.getCoverUrl());
        assertNull(second.getDescription());
    }
}
