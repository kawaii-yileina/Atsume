package com.elaina.search.config.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

/**
 * 后端实例信息文件：把 pid、监听端口和一次性的关闭密钥写到数据目录。
 *
 * 为什么需要它：桌面端每次启动的访问令牌都是新的，热重启或上次崩溃后
 * 遗留的 Java 进程用新令牌无法沟通，只能靠这个文件让启动器找到它并请它退出。
 * 文件里只有本机进程信息，不含访问令牌，网页读不到它。
 *
 * 写入时机选在 Web 服务器实际端口确定之后，避免端口被占用回退时记录错误端口。
 *
 * @author elaina
 */
@Component
public class BackendInstanceFile implements ApplicationListener<WebServerInitializedEvent> {

    private static final Logger log = LoggerFactory.getLogger(BackendInstanceFile.class);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path path;

    /**
     * 关闭密钥只用于“请这个后端退出”，不参与业务接口鉴权。
     * 单独生成是为了让新启动的进程无需知道旧进程的访问令牌也能完成清理。
     */
    private final String shutdownKey = randomKey();

    /**
     * 本进程 pid；只有确认文件属于自己时才允许删除，避免误删后继实例的文件。
     */
    private volatile Long ownedPid;

    public BackendInstanceFile(
            @Value("${atsume.local-api.instance-file:./data/backend.json}") String filePath) {
        this.path = Paths.get(filePath).toAbsolutePath().normalize();
    }

    @Override
    public void onApplicationEvent(WebServerInitializedEvent event) {
        write(event.getWebServer().getPort());
    }

    public String getShutdownKey() {
        return shutdownKey;
    }

    public Path getPath() {
        return path;
    }

    /**
     * 写入实例信息。写失败只影响崩溃后的清理能力，不能阻止服务启动。
     */
    private void write(int port) {
        long currentPid = ProcessHandle.current().pid();
        String payload = "{\"pid\":" + currentPid
                + ",\"port\":" + port
                + ",\"startedAt\":\"" + OffsetDateTime.now() + "\""
                + ",\"shutdownKey\":\"" + shutdownKey + "\"}";
        try {
            Files.createDirectories(path.getParent());
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temp, payload, StandardCharsets.UTF_8);
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            ownedPid = currentPid;
            log.info("本地接口实例信息已写入：{}（端口 {}）", path, port);
        } catch (IOException e) {
            log.warn("写入本地接口实例信息失败：{}", path, e);
        }
    }

    /**
     * 正常退出时删除实例文件，下一次启动就无需再尝试关闭一个已经不存在的进程。
     */
    @PreDestroy
    public void removeOwnedFile() {
        if (ownedPid == null) {
            return;
        }
        try {
            if (!Files.exists(path)) {
                return;
            }
            String content = Files.readString(path, StandardCharsets.UTF_8);
            if (content.contains("\"pid\":" + ownedPid)) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            log.debug("删除本地接口实例信息失败：{}", path, e);
        }
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
