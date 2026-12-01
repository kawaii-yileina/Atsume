package com.elaina.search.script.skill;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.FileCopyUtils;

/**
 * 契约文档完整性测试：文档被截断时模型只能看到半篇，最容易猜错脚本 API。
 *
 * @author elaina
 */
class ScriptContractDocumentTest {

    @Test
    @DisplayName("契约文档长度不超过注入上限")
    void should_fit_skill_text_limit() throws Exception {
        String content = readContract();

        assertTrue(content.length() <= new ScriptProperties().getDevSkillTextLimit(),
                "契约文档 " + content.length() + " 字符，超过注入上限");
    }

    @Test
    @DisplayName("契约文档写明语法限制和脚本 API")
    void should_document_syntax_rules() throws Exception {
        String content = readContract();

        assertTrue(content.contains("禁止 `async`/`await`"));
        assertTrue(content.contains("http.get"));
        assertTrue(content.contains("fetchPage"));
    }

    private String readContract() throws Exception {
        ClassPathResource resource = new ClassPathResource("script-skills/script-contract.md");
        return FileCopyUtils.copyToString(
                new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
    }
}
