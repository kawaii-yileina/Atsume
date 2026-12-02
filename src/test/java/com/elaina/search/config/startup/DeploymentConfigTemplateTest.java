package com.elaina.search.config.startup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 外部部署配置模板只生成一次，且不能覆盖用户已经修改过的文件。
 *
 * @author elaina
 */
class DeploymentConfigTemplateTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("首次启动生成模板")
    void should_create_template_when_missing() throws Exception {
        DeploymentConfigTemplate template =
                new DeploymentConfigTemplate(tempDir.toString());

        template.ensureTemplate();

        Path file = template.configFile();
        assertTrue(Files.exists(file));
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("DANDANPLAY_APP_ID"));
    }

    @Test
    @DisplayName("已有配置时不覆盖用户修改")
    void should_not_overwrite_existing_config() throws Exception {
        DeploymentConfigTemplate template =
                new DeploymentConfigTemplate(tempDir.toString());
        Path file = template.configFile();
        Files.createDirectories(file.getParent());
        Files.writeString(file, "atsume:\n  bangumi:\n    mirror: \"https://example.com\"\n",
                StandardCharsets.UTF_8);

        template.ensureTemplate();

        assertEquals("atsume:\n  bangumi:\n    mirror: \"https://example.com\"\n",
                Files.readString(file, StandardCharsets.UTF_8));
    }
}
