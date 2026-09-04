package com.elaina.search.manager;

import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 敏感词 DFA 管理器单元测试（纯逻辑，无网络无容器）
 * <p>词库来自 main/resources/sensitive_words.txt（测试 classpath 可见）。</p>
 *
 * @author elaina
 */
class SensitiveWordManagerTest {

    private SensitiveWordManager sensitiveWordManager;

    @BeforeEach
    void setUp() {
        sensitiveWordManager = new SensitiveWordManager();
        sensitiveWordManager.init();
    }

    @Test
    @DisplayName("命中检测：文本包含词库词时返回 true 并命中全部词")
    void should_match_all_sensitive_words() {
        String text = "这是一个赌博相关的诈骗文本";
        assertTrue(sensitiveWordManager.contains(text));
        Set<String> hits = sensitiveWordManager.matchAll(text);
        assertTrue(hits.contains("赌博"));
        assertTrue(hits.contains("诈骗"));
        assertEquals(2, hits.size());
    }

    @Test
    @DisplayName("未命中：正常文本不误报")
    void should_not_match_normal_text() {
        String text = "Spring Boot 聚合搜索平台教程";
        assertFalse(sensitiveWordManager.contains(text));
        assertTrue(sensitiveWordManager.matchAll(text).isEmpty());
    }

    @Test
    @DisplayName("脱敏：命中词替换为等长星号，其余文本保留")
    void should_desensitize_hit_words() {
        String desensitized = sensitiveWordManager.desensitize("这里有赌博内容");
        assertEquals("这里有**内容", desensitized);
    }

    @Test
    @DisplayName("空文本与空词库边界：不抛异常返回原值")
    void should_handle_blank_text_safely() {
        assertFalse(sensitiveWordManager.contains(""));
        assertFalse(sensitiveWordManager.contains(null));
        assertEquals("", sensitiveWordManager.desensitize(""));
    }

    @Test
    @DisplayName("词库统计：加载后词量应大于 0")
    void should_count_words_after_load() {
        assertTrue(sensitiveWordManager.wordCount() > 0);
    }
}
