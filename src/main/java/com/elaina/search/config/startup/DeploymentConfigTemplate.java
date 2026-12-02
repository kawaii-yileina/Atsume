package com.elaina.search.config.startup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 首次启动时生成可选的外部部署配置模板。
 *
 * 模板全部是注释，应用不会读取到任何生效值；用户取消注释后，
 * 启动器通过 {@code --spring.config.additional-location} 把该文件纳入配置。
 * 文件存在时不覆盖，避免冲掉用户修改。
 *
 * @author elaina
 */
@Component
public class DeploymentConfigTemplate {

    private static final Logger log = LoggerFactory.getLogger(DeploymentConfigTemplate.class);

    private static final String FILE_NAME = "atsume.yml";

    private static final String TEMPLATE = """
            # Atsume 部署配置（可选覆盖）
            #
            # 本文件只放部署相关参数。删除本文件会恢复内置默认值。
            # 密钥不写入本文件：
            #   - 弹弹play：通过 DANDANPLAY_APP_ID / DANDANPLAY_APP_SECRET 环境变量注入
            #   - 模型 API Key：在“脚本工坊 → 模型”里配置，由本地密钥加密保存
            #
            # 取消注释后按需修改，重启应用生效。

            # atsume:
            #   bangumi:
            #     mirror: "https://api.bangumi.lat"
            #
            #   script:
            #     external-dir: "D:/Atsume/scripts"
            #     skill-dirs:
            #       - "D:/Atsume/skills"
            #
            #   crawler:
            #     browser:
            #       chrome-path: "C:/Program Files/Google/Chrome/Application/chrome.exe"
            #       remote-debugging-url: ""
            #       proxy-server: ""
            #       proxies: []
            #
            #   ai:
            #     base-url: "https://open.bigmodel.cn/api/paas/v4"
            #     model: "glm-4-flash"
            #     spill:
            #       dir: ""
            """;

    private final Path configDir;

    public DeploymentConfigTemplate(@Value("${ATSUME_DATA_DIR:./data}") String dataDir) {
        this.configDir = Paths.get(dataDir, "config").toAbsolutePath().normalize();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void ensureTemplate() {
        Path file = configDir.resolve(FILE_NAME);
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(configDir);
            Files.writeString(file, TEMPLATE, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            log.info("deployment config template created, path={}", file);
        } catch (IOException e) {
            // 模板只用于方便用户覆盖配置，写入失败不能影响应用启动。
            log.warn("deployment config template not written, path={}, reason={}",
                    file, e.getClass().getSimpleName());
        }
    }

    Path configFile() {
        return configDir.resolve(FILE_NAME);
    }
}
