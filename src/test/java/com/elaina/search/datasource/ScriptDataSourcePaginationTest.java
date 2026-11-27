package com.elaina.search.datasource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.script.ScriptDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.store.FileScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 聚合分页测试：多个脚本轮转合并后，翻页不能丢条目、不能重复。
 *
 * 用可以按 pageSize 任意取数的脚本做基线，逐页收集并与完整轮转序列比对，
 * 覆盖来源数大于页大小、来源长度不一致等场景。
 *
 * @author elaina
 */
class ScriptDataSourcePaginationTest {

    @TempDir
    Path tempDir;

    /** 每个脚本可提供的结果总数。 */
    private static final int ITEMS_PER_SCRIPT = 50;

    /** 总页数 = 3 个脚本 × 50 条 ÷ 每页 20 条，向上取整。 */
    private static final int TOTAL_PAGES = 8;

    @Test
    @DisplayName("三个脚本按 20 条分页：翻完所有页得到完整轮转序列，无丢失无重复")
    void should_page_through_all_scripts_without_losing_items() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource(
                "album", registryWithThreeScripts(), ImageProxy.IDENTITY, 3, 10);

        List<String> collected = new ArrayList<>();
        for (int pageNum = 1; pageNum <= TOTAL_PAGES; pageNum++) {
            IPage<GalleryItem> page = dataSource.doSearch("分页", pageNum, 20);
            assertTrue(page.getRecords().size() <= 20, "单页不能超过请求条数");
            List<String> titles = page.getRecords().stream().map(GalleryItem::getTitle).toList();
            // 页内也不能重复：重复说明轮转下标算错了
            assertEquals(titles.size(), new HashSet<>(titles).size(), "同一页出现重复条目");
            collected.addAll(titles);
        }

        List<String> expected = new ArrayList<>();
        for (int itemIndex = 0; itemIndex < ITEMS_PER_SCRIPT; itemIndex++) {
            for (String source : List.of("A", "B", "C")) {
                expected.add(source + itemIndex);
            }
        }

        assertEquals(expected.size(), collected.size(), "翻完全部页应拿到所有条目");
        assertEquals(expected, collected, "分页顺序必须与完整轮转序列一致");
        assertEquals(expected.size(), new HashSet<>(collected).size());
    }

    @Test
    @DisplayName("第 2 页紧接第 1 页，不跳过任何条目")
    void should_continue_from_previous_page() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource(
                "album", registryWithThreeScripts(), ImageProxy.IDENTITY, 3, 10);

        List<GalleryItem> first = dataSource.doSearch("分页", 1, 20).getRecords();
        List<GalleryItem> second = dataSource.doSearch("分页", 2, 20).getRecords();

        assertEquals(20, first.size());
        assertEquals(20, second.size());
        // 第 1 页最后一条与第 2 页第一条在完整序列里必须相邻
        String lastOfFirst = first.get(first.size() - 1).getTitle();
        String firstOfSecond = second.get(0).getTitle();
        assertEquals(adjacentTitle(lastOfFirst), firstOfSecond);
    }

    @Test
    @DisplayName("来源数多于每页条数时也不能丢条目")
    void should_keep_items_when_more_scripts_than_page_size() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource(
                "illustration", registryWithManyScripts(30), ImageProxy.IDENTITY, 3, 10);

        Set<String> titles = new HashSet<>();
        List<String> order = new ArrayList<>();
        for (int pageNum = 1; pageNum <= 4; pageNum++) {
            IPage<GalleryItem> page = dataSource.doSearch("分页", pageNum, 20);
            for (GalleryItem item : page.getRecords()) {
                titles.add(item.getTitle());
                order.add(item.getTitle());
            }
        }

        // 30 个脚本各 2 条 = 60 条，每页 20 条正好 3 页；第 4 页为空
        assertEquals(60, order.size());
        assertEquals(60, titles.size());
    }

    /**
     * 已知序列里相邻的下一项：A0 -> B0，C0 -> A1。
     */
    private String adjacentTitle(String title) {
        char source = title.charAt(0);
        int index = Integer.parseInt(title.substring(1));
        return switch (source) {
            case 'A' -> "B" + index;
            case 'B' -> "C" + index;
            default -> "A" + (index + 1);
        };
    }

    private ScriptRegistry registryWithThreeScripts() throws Exception {
        for (String name : List.of("A", "B", "C")) {
            writeScript(name, ITEMS_PER_SCRIPT);
        }
        return loadRegistry();
    }

    private void writeScript(String prefix, int total) throws Exception {
        Files.writeString(tempDir.resolve("page-" + prefix + ".js"),
                scriptSource(prefix, "album", total), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("来源长度不一致时跳过已耗尽来源，翻页仍不丢条目")
    void should_not_lose_items_when_source_lengths_differ() throws Exception {
        writeScript("A", 100);
        writeScript("B", 3);
        writeScript("C", 100);
        ScriptDataSource dataSource = new ScriptDataSource(
                "album", loadRegistry(), ImageProxy.IDENTITY, 3, 10);

        List<String> collected = new ArrayList<>();
        for (int pageNum = 1; pageNum <= 11; pageNum++) {
            IPage<GalleryItem> page = dataSource.doSearch("分页", pageNum, 20);
            assertTrue(page.getRecords().size() <= 20);
            page.getRecords().forEach(item -> collected.add(item.getTitle()));
        }

        // 100 + 3 + 100 = 203 条，必须全部出现且不重复
        assertEquals(203, collected.size());
        assertEquals(203, new HashSet<>(collected).size());
        assertTrue(collected.contains("A99"));
        assertTrue(collected.contains("B2"));
        assertTrue(collected.contains("C99"));
        // B 只有 3 条，第 3 轮之后只剩 A、C 两个来源轮转
        assertEquals(List.of("A0", "B0", "C0", "A1", "B1", "C1", "A2", "B2", "C2",
                        "A3", "C3", "A4", "C4"),
                collected.subList(0, 13));

        IPage<GalleryItem> first = dataSource.doSearch("分页", 1, 20);
        assertEquals(203, first.getTotal());
    }

    private ScriptRegistry registryWithManyScripts(int count) throws Exception {
        for (int i = 0; i < count; i++) {
            String prefix = String.format("S%02d", i);
            Files.writeString(tempDir.resolve("many-" + i + ".js"),
                    scriptSource(prefix, "illustration", 2), StandardCharsets.UTF_8);
        }
        return loadRegistry();
    }

    /**
     * 生成一个按 page/pageSize 返回连续条目的脚本；条目编号从 0 开始，
     * 与真实脚本的「页码 × 页大小」语义保持一致。
     */
    private String scriptSource(String prefix, String searchType, int total) {
        return """
                /* atsume-script
                {"name":"%s","searchType":"%s","displayName":"%s","requiresAuth":false}
                */
                function search(k, p, o) {
                  var size = (o && o.filters && o.filters.pageSize) || 10;
                  var start = (p - 1) * size;
                  var items = [];
                  for (var i = 0; i < size && start + i < %d; i++) {
                    var idx = start + i;
                    items.push({ kind: 'gallery', title: '%s' + idx,
                      url: 'https://example.com/%s/' + idx,
                      galleryUrl: 'https://example.com/%s/' + idx });
                  }
                  return { items: items, total: %d };
                }
                """.formatted(prefix, searchType, prefix, total, prefix, prefix, prefix, total);
    }

    private ScriptRegistry loadRegistry() {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        ScriptRegistry registry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new FileScriptStore(properties)), null);
        registry.load();
        return registry;
    }
}
