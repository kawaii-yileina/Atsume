package com.elaina.search.ai.runtime.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import com.elaina.search.ai.runtime.spill.FileSpillStore;
import com.elaina.search.ai.runtime.spill.SpillProperties;
import com.elaina.search.ai.runtime.spill.SpillReadResult;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TruncatingToolResultPolicyTest {

    @TempDir
    Path tempDir;

    private FileSpillStore spillStore;

    private TruncatingToolResultPolicy policy;

    @BeforeEach
    void setUp() {
        SpillProperties spillProperties = new SpillProperties();
        spillProperties.setDir(tempDir.toString());
        spillStore = new FileSpillStore(spillProperties);

        ToolResultProperties properties = new ToolResultProperties();
        properties.setMaxChars(100);
        properties.setHeadChars(40);
        properties.setTailChars(20);
        policy = new TruncatingToolResultPolicy(properties, spillStore);
    }

    @Test
    @DisplayName("短结果原样返回，不落盘")
    void should_keep_short_content() {
        ToolResult result = policy.apply(new ToolResultRequest("1", "fetchPage", "short"));

        assertFalse(result.truncated());
        assertEquals("short", result.content());
        assertEquals(null, result.spillPath());
    }

    @Test
    @DisplayName("长结果保留头尾、落盘完整内容并可按偏移回读")
    void should_truncate_and_spill_long_content() {
        String content = "H".repeat(200) + "M".repeat(200) + "T".repeat(200);

        ToolResult result = policy.apply(new ToolResultRequest("42", "fetchJson", content));

        assertTrue(result.truncated());
        assertTrue(result.content().startsWith("H".repeat(40)));
        assertTrue(result.content().endsWith("T".repeat(20)));
        assertTrue(result.content().contains("已省略"));
        assertNotNull(result.spillPath());

        SpillReadResult firstPage = spillStore.read(result.spillPath(), 0, 4_000);
        assertEquals(content, firstPage.content());
        assertEquals(content.length(), firstPage.totalChars());
    }

    @Test
    @DisplayName("落盘关闭时仍截断，但不返回路径")
    void should_truncate_without_spill_when_disabled() {
        ToolResultProperties properties = new ToolResultProperties();
        properties.setMaxChars(30);
        properties.setHeadChars(10);
        properties.setTailChars(5);
        properties.setSpillEnabled(false);
        TruncatingToolResultPolicy noSpill = new TruncatingToolResultPolicy(properties, spillStore);

        ToolResult result = noSpill.apply(new ToolResultRequest("1", "tool", "x".repeat(100)));

        assertTrue(result.truncated());
        assertEquals(null, result.spillPath());
        assertTrue(result.content().contains("完整内容未落盘"));
    }
}
