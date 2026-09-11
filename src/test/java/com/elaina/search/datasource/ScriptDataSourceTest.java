package com.elaina.search.datasource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.config.ScriptProperties;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.script.GalleryScriptEngine;
import com.elaina.search.script.ScriptRegistry;
import com.elaina.search.script.store.ClasspathScriptStore;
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
                List.of(new ClasspathScriptStore(), new FileScriptStore(properties)));

        Files.writeString(tempDir.resolve("s1.js"), """
                /* nexus-script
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
                /* nexus-script
                {"name":"src2","searchType":"illustration","displayName":"源二","requiresAuth":false}
                */
                function search(k, p, o) { throw new Error('boom'); }
                """, StandardCharsets.UTF_8);

        Files.writeString(tempDir.resolve("s3.js"), """
                /* nexus-script
                {"name":"src3","searchType":"album","displayName":"源三","requiresAuth":false}
                */
                function search(k, p, o) {
                  return { items: [ { kind: 'gallery', title: k + '-album', url: 'https://telegra.ph/x-01-01',
                    galleryUrl: 'https://telegra.ph/x-01-01' } ] };
                }
                """, StandardCharsets.UTF_8);

        newRegistry.load();
        this.registry = newRegistry;
        return newRegistry;
    }

    @Test
    @DisplayName("多脚本合并：故障脚本被隔离，正常脚本结果归一化返回")
    void should_merge_and_isolate() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("illustration", registryWithScripts());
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
        ScriptDataSource dataSource = new ScriptDataSource("album", registryWithScripts());
        IPage<GalleryItem> page = dataSource.doSearch("蕾姆", 1, 10);
        assertEquals(1, page.getRecords().size());
        assertEquals("gallery", page.getRecords().get(0).getKind());
        assertEquals("https://telegra.ph/x-01-01", page.getRecords().get(0).getGalleryUrl());
    }

    @Test
    @DisplayName("空脚本集：返回空页不抛错")
    void should_return_empty_for_missing_type() throws Exception {
        ScriptDataSource dataSource = new ScriptDataSource("video", registryWithScripts());
        IPage<GalleryItem> page = dataSource.doSearch("x", 1, 10);
        assertTrue(page.getRecords().isEmpty());
    }
}
