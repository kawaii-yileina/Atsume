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
import com.elaina.search.datasource.script.ScriptDataSource;
import com.elaina.search.model.GalleryItem;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.dto.search.SearchFilters;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.script.image.ImageProxyResult;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.store.FileScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 脚本数据源行为基线：筛选透传、分页元信息、字段别名与图片代理分支。
 *
 * @author elaina
 */
class ScriptDataSourceBehaviorTest {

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

    private String script(String name, String extraMeta, String body) {
        return "/* atsume-script\n{\"name\":\"" + name + "\",\"searchType\":\"illustration\","
                + "\"displayName\":\"" + name + "\",\"requiresAuth\":false" + extraMeta + "}\n*/"
                + "\n" + body;
    }

    private ScriptDataSource dataSource(ScriptRegistry registry) {
        return new ScriptDataSource("illustration", registry, ImageProxy.IDENTITY, 3, 10);
    }

    private ScriptDataSource dataSource(ScriptRegistry registry, ImageProxy proxy) {
        return new ScriptDataSource("illustration", registry, proxy, 3, 10);
    }

    @Test
    @DisplayName("筛选条件透传到脚本 opts.filters")
    void should_pass_filters_to_script() throws Exception {
        String echo = script("echo", ",\"filters\":[\"tagsInclude\"]", """
                function search(k, p, o) {
                  return { items: [ { kind: 'image', title: 'F:' + JSON.stringify(o.filters),
                    url: 'https://example.com/a.jpg' } ] };
                }
                """);
        ScriptDataSource dataSource = dataSource(registry(echo));
        SearchFilters filters = new SearchFilters();
        filters.setTagsInclude(List.of("tagx"));

        IPage<GalleryItem> page = dataSource.doSearch("x", 1, 10,
                SearchContext.empty(), null, filters);

        String title = page.getRecords().get(0).getTitle();
        assertTrue(title.contains("\"tagsInclude\":[\"tagx\"]"), title);
        assertTrue(title.contains("\"pageSize\":10"), title);
    }

    @Test
    @DisplayName("totalPages 与 hasNext 参与总数推算")
    void should_derive_total_from_page_metadata() throws Exception {
        String pages = script("pages", "", """
                function search(k, p, o) {
                  return { items: [ { title: 'T', url: 'https://example.com/t.jpg' } ], totalPages: 3 };
                }
                """);
        IPage<GalleryItem> viaPages = dataSource(registry(pages)).doSearch("x", 1, 10);
        assertEquals(30, viaPages.getTotal());

        String last = script("last", "", """
                function search(k, p, o) {
                  if (p === 2) {
                    return { items: [
                      { title: 'L1', url: 'https://example.com/l1.jpg' },
                      { title: 'L2', url: 'https://example.com/l2.jpg' }
                    ], hasNext: false };
                  }
                  var items = [];
                  for (var i = 0; i < 10; i++) {
                    items.push({ title: 'P' + i, url: 'https://example.com/p' + i + '.jpg' });
                  }
                  return { items: items, hasNext: true };
                }
                """);
        IPage<GalleryItem> viaLast = dataSource(registry(last)).doSearch("x", 2, 10);
        assertEquals(12, viaLast.getTotal());
    }

    @Test
    @DisplayName("detailUrl/coverUrl 别名映射为 url/thumbUrl")
    void should_map_legacy_field_aliases() throws Exception {
        String aliases = script("alias", "", """
                function search(k, p, o) {
                  return { items: [
                    { kind: 'image', title: 'A', detailUrl: 'https://example.com/detail',
                      coverUrl: 'https://example.com/cover.jpg' },
                    { kind: 'image', title: 'B', image: 'https://example.com/image.jpg' }
                  ] };
                }
                """);
        IPage<GalleryItem> page = dataSource(registry(aliases)).doSearch("x", 1, 10);

        GalleryItem first = page.getRecords().get(0);
        assertEquals("https://example.com/detail", first.getUrl());
        assertEquals("https://example.com/cover.jpg", first.getThumbUrl());
        GalleryItem second = page.getRecords().get(1);
        assertNull(second.getUrl());
        assertEquals("https://example.com/image.jpg", second.getThumbUrl());
    }

    @Test
    @DisplayName("imageProxy=true 时所有图片经代理并注入详情页 Referer")
    void should_proxy_all_images_when_flag_enabled() throws Exception {
        String proxied = script("proxyall", ",\"imageProxy\":true", """
                function search(k, p, o) {
                  return { items: [ { kind: 'image', title: 'P',
                    url: 'https://example.com/post/1', thumbUrl: 'https://img.example.com/a.jpg' } ] };
                }
                """);
        IPage<GalleryItem> page = dataSource(registry(proxied), new RecordingProxy())
                .doSearch("x", 1, 10);

        assertEquals("credential:https://img.example.com/a.jpg:example.com:proxyall",
                page.getRecords().get(0).getDisplayUrl());
    }

    @Test
    @DisplayName("仅配置 imageProxyHosts 时按主机白名单代理")
    void should_proxy_hosts_only_when_legacy_config_used() throws Exception {
        String legacy = script("proxyhosts", ",\"imageProxyHosts\":[\"img.example.com\"]", """
                function search(k, p, o) {
                  return { items: [ { kind: 'image', title: 'P',
                    url: 'https://example.com/post/1', thumbUrl: 'https://img.example.com/a.jpg' } ] };
                }
                """);
        IPage<GalleryItem> page = dataSource(registry(legacy), new RecordingProxy())
                .doSearch("x", 1, 10);

        assertEquals("hosts:https://img.example.com/a.jpg:proxyhosts",
                page.getRecords().get(0).getDisplayUrl());
    }

    @Test
    @DisplayName("未配置代理时 displayUrl 保持为空")
    void should_leave_display_url_empty_without_proxy_config() throws Exception {
        String plain = script("plain", "", """
                function search(k, p, o) {
                  return { items: [ { kind: 'image', title: 'P', url: 'https://example.com/a.jpg' } ] };
                }
                """);
        IPage<GalleryItem> page = dataSource(registry(plain), new RecordingProxy())
                .doSearch("x", 1, 10);

        assertNull(page.getRecords().get(0).getDisplayUrl());
    }

    /**
     * 可记录代理分支的测试替身。
     */
    private static final class RecordingProxy implements ImageProxy {

        @Override
        public boolean supports(String sourceUrl) {
            return false;
        }

        @Override
        public boolean supports(String sourceUrl, List<String> imageProxyHosts) {
            return imageProxyHosts != null && !imageProxyHosts.isEmpty();
        }

        @Override
        public String toDisplayUrl(String sourceUrl) {
            return "identity:" + sourceUrl;
        }

        @Override
        public String toDisplayUrl(String sourceUrl, List<String> imageProxyHosts) {
            return "hosts:" + sourceUrl;
        }

        @Override
        public String toDisplayUrl(String sourceUrl, String credentialHost) {
            return "credential:" + sourceUrl + ":" + credentialHost;
        }

        @Override
        public String toDisplayUrl(String sourceUrl, String credentialHost, String sourceName) {
            return "credential:" + sourceUrl + ":" + credentialHost + ":" + sourceName;
        }

        @Override
        public String toDisplayUrlForHosts(String sourceUrl, List<String> imageProxyHosts,
                                           String sourceName) {
            return "hosts:" + sourceUrl + ":" + sourceName;
        }

        @Override
        public ImageProxyResult fetch(String sourceUrl) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ImageProxyResult fetch(String sourceUrl, String credentialHost, String sourceName) {
            throw new UnsupportedOperationException();
        }
    }
}
