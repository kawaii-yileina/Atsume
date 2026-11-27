package com.elaina.search.script;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.store.ClasspathScriptStore;
import com.elaina.search.script.store.FileScriptStore;
import com.elaina.search.script.store.ScriptStore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 脚本注册中心测试：元数据解析、外部目录装载、热重载、失败计数
 *
 * @author elaina
 */
class ScriptRegistryTest {

    @TempDir
    Path tempDir;

    private ScriptRegistry newRegistry(String externalDir) {
        ScriptProperties properties = new ScriptProperties();
        properties.setExternalDir(externalDir);
        return new ScriptRegistry(new GalleryScriptEngine(properties),
                List.of(new ClasspathScriptStore(), new FileScriptStore(properties)), null);
    }

    private static final String VALID_SCRIPT = """
            /* atsume-script
            {"name":"testsource","searchType":"picture","displayName":"测试源","description":"单测","requiresAuth":false}
            */
            function search(keyword, page, opts) {
              if (keyword === '__fail__') { throw new Error('boom'); }
              return { items: [{ title: keyword, url: 'https://example.com/x' }] };
            }
            """;

    @Test
    @DisplayName("外部目录脚本装载 + 调用 + 失败计数（成功清零）")
    void should_load_and_invoke_with_failure_counter() throws Exception {
        Files.writeString(tempDir.resolve("testsource.js"), VALID_SCRIPT, StandardCharsets.UTF_8);
        ScriptRegistry registry = newRegistry(tempDir.toString());
        registry.load();
        // 内置脚本（danbooru/pixiv/cosplaytele）在测试 classpath 同样可见，故用包含断言
        assertTrue(registry.loadedScriptNames().contains("testsource"));
        ScriptDefinition definition = registry.getDefinition("testsource");
        assertNotNull(definition);
        assertTrue(definition.meta().isRequiresAuth() == false);

        Map<String, Object> result = registry.invokeSearch("testsource", "伊蕾娜", 1, null, com.elaina.search.model.context.SearchContext.empty());
        assertNotNull(result.get("items"));

        assertEquals(0, registry.failureCount("testsource"));
        assertThrows(ScriptExecutionException.class,
                () -> registry.invokeSearch("testsource", "__fail__", 1, null, com.elaina.search.model.context.SearchContext.empty()));
        assertEquals(1, registry.failureCount("testsource"));
        registry.invokeSearch("testsource", "ok", 1, null, com.elaina.search.model.context.SearchContext.empty());
        assertEquals(0, registry.failureCount("testsource"));
    }

    @Test
    @DisplayName("热重载：新增/更新脚本后 reload 立即可见")
    void should_reload_scripts() throws Exception {
        ScriptRegistry registry = newRegistry(tempDir.toString());
        registry.load();
        // 外部目录尚无脚本（内置脚本与本测试无关，仅看目标脚本状态）

        Files.writeString(tempDir.resolve("testsource.js"), VALID_SCRIPT, StandardCharsets.UTF_8);
        registry.reload();
        assertTrue(registry.loadedScriptNames().contains("testsource"));
    }

    @Test
    @DisplayName("非法脚本被拒绝：缺元数据头 / searchType 非法")
    void should_reject_invalid_scripts() throws Exception {
        Files.writeString(tempDir.resolve("nometa.js"),
                "function search(k, p, o) { return {}; }", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("badtype.js"), VALID_SCRIPT.replace("picture", "alien"),
                StandardCharsets.UTF_8);

        ScriptRegistry registry = newRegistry(tempDir.toString());
        registry.load();
        // 只断言非法脚本未被装载（内置脚本允许存在）
        assertNull(registry.getDefinition("nometa"));
        assertNull(registry.getDefinition("badtype"));
    }

    @Test
    @DisplayName("调用不存在的脚本抛业务异常")
    void should_throw_for_unknown_script() {
        ScriptRegistry registry = newRegistry("");
        registry.load();
        assertThrows(ScriptExecutionException.class,
                () -> registry.invokeSearch("ghost", "x", 1, null, com.elaina.search.model.context.SearchContext.empty()));
    }

    @Test
    @DisplayName("数据库同名脚本覆盖内置版本，注册表仍只有一条")
    void should_override_builtin_script_with_db_version() {
        ScriptProperties properties = new ScriptProperties();
        ScriptStore builtin = fixedStore("classpath", "内置版");
        ScriptStore database = fixedStore("db", "修复版");
        ScriptRegistry registry = new ScriptRegistry(
                new GalleryScriptEngine(properties), List.of(builtin, database), null);

        registry.load();

        assertEquals("修复版", registry.getDefinition("testsource").meta().getDisplayName());
        assertEquals(1, registry.getDefinitions().stream()
                .filter(def -> "testsource".equals(def.meta().getName())).count());
        assertTrue(registry.isBuiltinShadowed("testsource"));
    }

    /**
     * 固定内容的内存脚本存储：用于验证同名覆盖顺序，不碰真实文件。
     */
    private static ScriptStore fixedStore(String origin, String displayName) {
        String content = VALID_SCRIPT.replace("测试源", displayName);
        return new ScriptStore() {
            @Override
            public String origin() {
                return origin;
            }

            @Override
            public List<com.elaina.search.script.store.StoredScript> loadAll() {
                return List.of(new com.elaina.search.script.store.StoredScript(
                        content, origin + ":testsource.js"));
            }
        };
    }
}
