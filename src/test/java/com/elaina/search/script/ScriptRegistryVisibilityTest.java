package com.elaina.search.script;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptRegistry;

import java.util.List;
import java.util.Map;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.enums.ScriptVisibilityEnum;
import com.elaina.search.script.store.ScriptStore;
import com.elaina.search.script.store.StoredScript;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 注册表可见性测试（A4.1 §9.9）：装载时按归属/可见性构建，检索与调用按上下文过滤
 *
 * @author elaina
 */
class ScriptRegistryVisibilityTest {

    private static final String PUBLIC_SCRIPT = """
            /* nexus-script
            {"name":"pub","searchType":"illustration","displayName":"公开源","requiresAuth":false}
            */
            function search(k, p, o) {
              return { items: [{ title: k, url: 'https://example.com/pub' }] };
            }
            """;

    private static final String PRIVATE_SCRIPT = """
            /* nexus-script
            {"name":"priv","searchType":"illustration","displayName":"私有源","requiresAuth":false}
            */
            function search(k, p, o) {
              return { items: [{ title: k, url: 'https://example.com/priv' }] };
            }
            """;

    private ScriptRegistry newRegistry() {
        ScriptProperties properties = new ScriptProperties();
        GalleryScriptEngine engine = new GalleryScriptEngine(properties);
        ScriptStore store = new ScriptStore() {
            @Override
            public String origin() {
                return "test";
            }

            @Override
            public List<StoredScript> loadAll() {
                return List.of(
                        new StoredScript(PUBLIC_SCRIPT, "test:pub", null, ScriptVisibilityEnum.PUBLIC),
                        new StoredScript(PRIVATE_SCRIPT, "test:priv", 9L, ScriptVisibilityEnum.PRIVATE));
            }
        };
        ScriptRegistry registry = new ScriptRegistry(engine, List.of(store));
        registry.load();
        return registry;
    }

    private List<String> names(List<ScriptDefinition> definitions) {
        return definitions.stream().map(def -> def.meta().getName()).toList();
    }

    @Test
    @DisplayName("可见性过滤：匿名/他人仅见公开源，归属者与管理员可见私有源")
    void should_filter_by_visibility() {
        ScriptRegistry registry = newRegistry();
        List<String> anonymous = names(registry.getAccessibleDefinitions(SearchContext.anonymous()));
        assertTrue(anonymous.contains("pub"));
        assertFalse(anonymous.contains("priv"));

        List<String> owner = names(registry.getAccessibleDefinitions(SearchContext.of(9L)));
        assertTrue(owner.contains("priv"));

        List<String> other = names(registry.getAccessibleDefinitions(SearchContext.of(10L)));
        assertFalse(other.contains("priv"));

        List<String> admin = names(registry.getAccessibleDefinitions(SearchContext.of(10L, true)));
        assertTrue(admin.contains("priv"));
    }

    @Test
    @DisplayName("调用校验：他人调用私有源被拒，归属者可调用")
    void should_enforce_access_on_invoke() {
        ScriptRegistry registry = newRegistry();
        assertThrows(ScriptExecutionException.class,
                () -> registry.invokeSearch("priv", "x", 1, null, SearchContext.of(10L)));

        Map<String, Object> result = registry.invokeSearch("priv", "x", 1, null, SearchContext.of(9L));
        assertNotNull(result.get("items"));
    }
}
