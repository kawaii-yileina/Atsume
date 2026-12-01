package com.elaina.search.script.doctor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.skill.SkillProvider;
import com.elaina.search.service.script.ScriptRevisionService;
import com.elaina.search.service.script.ScriptSourceService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScriptDoctorToolsReadScriptTest {

    @Test
    @DisplayName("readScript 只返回首页并给出 next，readScriptRange 可以继续读")
    void should_paginate_script_content() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        String content = "A".repeat(9_000);
        when(registry.getDefinition("long")).thenReturn(
                new ScriptDefinition(new ScriptMeta(), null, "test", content));
        ScriptDoctorTools tools = toolsWith(registry);

        String first = tools.readScript("long");

        assertTrue(first.contains("总长度=9000"));
        assertTrue(first.contains("[next=4000]"));
        assertTrue(!first.contains("已到脚本末尾"));

        String second = tools.readScriptRange("long", 4_000, 4_000);
        assertTrue(second.contains("offset=4000"));
        assertTrue(second.contains("[next=8000]"));

        String last = tools.readScriptRange("long", 8_000, 4_000);
        assertTrue(last.contains("返回=1000"));
        assertTrue(last.contains("[已到脚本末尾]"));
    }

    @Test
    @DisplayName("readScriptRange 的 limit 被限制在上限内，offset 超出长度时返回空片段")
    void should_clamp_limit_and_offset() {
        ScriptRegistry registry = mock(ScriptRegistry.class);
        when(registry.getDefinition("long")).thenReturn(
                new ScriptDefinition(new ScriptMeta(), null, "test", "B".repeat(9_000)));
        ScriptDoctorTools tools = toolsWith(registry);

        String clamped = tools.readScriptRange("long", 0, 100_000);
        assertTrue(clamped.contains("返回=8000"));

        String beyond = tools.readScriptRange("long", 99_999, 4_000);
        assertTrue(beyond.contains("offset=9000"));
        assertTrue(beyond.contains("返回=0"));
        assertTrue(beyond.contains("[已到脚本末尾]"));
    }

    private ScriptDoctorTools toolsWith(ScriptRegistry registry) {
        ScriptProperties properties = new ScriptProperties();
        return new ScriptDoctorTools(properties, mock(SkillProvider.class), registry,
                mock(ScriptSourceService.class), mock(ScriptRevisionService.class));
    }
}
