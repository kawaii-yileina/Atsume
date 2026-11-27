package com.elaina.search.datasource;
import com.elaina.search.datasource.script.ScriptDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.store.FileScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本数据源适配器测试：多脚本合并、单脚本失败隔离、结果归一化
 *
 * @author elaina
 */
class ScriptDataSourceTest {

    @TempDir
    Path tempDir;

    private ScriptRegistry registry;

    private ScriptRegistry registryWithScripts() throws Exception {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        ScriptRegistry newRegistry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new FileScriptStore(properties)), null);

        Files.writeString(tempDir.resolve("s1.js"), """
                /* atsume-script
                {"name":"src1","searchType":"illustration","displayName":"源一","requiresAuth":false}
                */
                function search(k, p, o) {
                  return { items: [
                    { kind: 'image', title: k + '-a', url: 'https://example.com/a.jpg', thumbUrl: 'https://example.com/a_t.jpg',
                      tags: ['tag1', 'tag2'], author: 'artist', publishedAt: '2026-01-01', sourceUrl: 'https://example.com/a' }
                  ] };
                }
                """, StandardCharsets.UTF_8);

        // 故障脚本：验证失败隔离
        Files.writeString(tempDir.resolve("s2.js"), """
                /* atsume-script
                {"name":"src2","searchType":"illustration","displayName":"源二","requiresAuth":false}
                */
                function search(k, p, o) { throw new Error('boom'); }
                """, StandardCharsets.UTF_8);

        Files.writeString(tempDir.resolve("s3.js"), """
                /* atsume-script
                {"name":"src3","searchType":"album","displayName":"源三","requiresAuth":false}
                */
                function search(k, p, o) {
                  return { items: [ { kind: 'gallery', title: k + '-album', url: 'https://telegra.ph/x-01-01',
                    galleryUrl: 'https://telegra.ph/x-01-01' } ] };
                }
                """, StandardCharsets.UTF_8);

        // 恶意脚本：输出 javascript:/data: 地址，适配器必须丢弃
        Files.writeString(tempDir.resolve("s4.js"), """
                /* atsume-script
                {"name":"src4","searchType":"illustration","displayName":"恶意源","requiresAuth":false}
                */
                function search(k, p, o) {
                  return { items: [
                    { kind: 'image', title: 'bad', url: 'javascript:alert(1)', thumbUrl: 'data:text/html,x' }
                  ] };
                }
                """, StandardCharsets.UTF_8);

        newRegistry.load();
        this.registry = newRegistry;
        return newRegistry;
    }

    @Test
    @DisplayName("多脚本合并：故障脚本被隔离，正常脚本结果归一化返回")
    void should_merge_and_isolate() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("illustration", registryWithScripts(), ImageProxy.IDENTITY, 3, 10);
        assertEquals("illustration", dataSource.getType());

        IPage<GalleryItem> page = dataSource.doSearch("伊蕾娜", 1, 10);
        // src1 正常返回 1 条，src2 故障被隔离
        assertEquals(1, page.getRecords().size());
        assertEquals(1, page.getTotal());
        GalleryItem item = page.getRecords().get(0);
        assertEquals("image", item.getKind());
        assertEquals("伊蕾娜-a", item.getTitle());
        assertEquals("源一", item.getSourceName());
        assertEquals(List.of("tag1", "tag2"), item.getTags());
        assertEquals("https://example.com/a", item.getSourceUrl());
        // 故障脚本失败计数 +1（A2.5 诊断数据基础）
        assertEquals(1, registry.failureCount("src2"));
    }

    @Test
    @DisplayName("album 类型：图集条目 kind=gallery 且带 galleryUrl")
    void should_normalize_gallery_items() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("album", registryWithScripts(), ImageProxy.IDENTITY, 3, 10);
        IPage<GalleryItem> page = dataSource.doSearch("蕾姆", 1, 10);
        assertEquals(1, page.getRecords().size());
        assertEquals("gallery", page.getRecords().get(0).getKind());
        assertEquals("https://telegra.ph/x-01-01", page.getRecords().get(0).getGalleryUrl());
    }

    @Test
    @DisplayName("脚本输出的非法协议地址（javascript:/data:）被丢弃，不进入前端")
    void should_drop_non_http_urls_from_script_output() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("illustration", registryWithScripts(), ImageProxy.IDENTITY, 3, 10);
        IPage<GalleryItem> page = dataSource.doSearch("x", 1, 10);
        assertTrue(page.getRecords().stream().noneMatch(item -> "bad".equals(item.getTitle())));
        assertTrue(page.getRecords().stream()
                .allMatch(item -> item.getUrl() == null || item.getUrl().startsWith("http")));
    }

    @Test
    @DisplayName("源健康分降级：连续失败达阈值的脚本被跳过，不再重复触发失败")
    void should_skip_script_after_repeated_failures() throws Exception {
        ScriptRegistry newRegistry = registryWithScripts();
        ScriptDataSource dataSource = new ScriptDataSource("illustration", newRegistry, ImageProxy.IDENTITY, 3, 10);

        for (int i = 0; i < 4; i++) {
            IPage<GalleryItem> page = dataSource.doSearch("伊蕾娜", 1, 10);
            assertEquals(1, page.getRecords().size());
        }
        // 前 3 次失败计数累加到 3，第 4 次被降级跳过，计数不再增长
        assertEquals(3, newRegistry.failureCount("src2"));
    }

    @Test
    @DisplayName("空脚本集：返回空页不抛错")
    void should_return_empty_for_missing_type() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("video", registryWithScripts(), ImageProxy.IDENTITY, 3, 10);
        IPage<GalleryItem> page = dataSource.doSearch("x", 1, 10);
        assertTrue(page.getRecords().isEmpty());
    }

    @Test
    @DisplayName("多脚本轮转合并：每个脚本都进入本页，且脚本回传的真实总数被采纳")
    void should_interleave_scripts_and_use_real_total() throws Exception {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(tempDir.toString());
        ScriptRegistry registry = new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new FileScriptStore(properties)), null);
        Files.writeString(tempDir.resolve("alpha.js"), """
                /* atsume-script
                {"name":"alpha","searchType":"album","displayName":"甲","requiresAuth":false}
                */
                function search(k, p, o) {
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ kind: 'gallery', title: 'A' + p + '-' + i,
                      url: 'https://example.com/a/' + p + '/' + i, galleryUrl: 'https://example.com/a/' + p + '/' + i });
                  }
                  return { items: items, total: 100 };
                }
                """, StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("beta.js"), """
                /* atsume-script
                {"name":"beta","searchType":"album","displayName":"乙","requiresAuth":false}
                */
                function search(k, p, o) {
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ kind: 'gallery', title: 'B' + p + '-' + i,
                      url: 'https://example.com/b/' + p + '/' + i, galleryUrl: 'https://example.com/b/' + p + '/' + i });
                  }
                  return { items: items };
                }
                """, StandardCharsets.UTF_8);
        registry.load();

        ScriptDataSource dataSource = new ScriptDataSource("album", registry, ImageProxy.IDENTITY, 3, 10);
        IPage<GalleryItem> page = dataSource.doSearch("x", 1, 10);
        // 每脚本预算 = 10/2 = 5，轮转合并后本页 10 条，两个源各占 5 条（不再被先注册脚本吃满）
        assertEquals(10, page.getRecords().size());
        long alpha = page.getRecords().stream().filter(i -> "甲".equals(i.getSourceName())).count();
        long beta = page.getRecords().stream().filter(i -> "乙".equals(i.getSourceName())).count();
        assertEquals(5, alpha);
        assertEquals(5, beta);
        // alpha 回传 total=100，beta 未回传：采纳真实总数
        assertEquals(100, page.getTotal());
    }
}
