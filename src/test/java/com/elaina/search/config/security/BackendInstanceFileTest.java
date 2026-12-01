package com.elaina.search.config.security;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 实例信息文件是启动器清理遗留进程的唯一依据，必须包含 pid、实际端口和关闭密钥。
 */
class BackendInstanceFileTest {

    @TempDir
    Path tempDir;

    @Test
    void 写入pid端口和关闭密钥() throws Exception {
        Path file = tempDir.resolve("backend.json");
        BackendInstanceFile instanceFile = instanceFileAt(file);

        instanceFile.onApplicationEvent(eventOnPort(17890));

        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("\"pid\":" + ProcessHandle.current().pid()), content);
        assertTrue(content.contains("\"port\":17890"), content);
        assertTrue(content.contains("\"shutdownKey\":\"" + instanceFile.getShutdownKey() + "\""), content);
        assertFalse(instanceFile.getShutdownKey().isBlank(), "关闭密钥不能为空");
    }

    @Test
    void 正常退出时删除自己写的实例文件() throws Exception {
        Path file = tempDir.resolve("backend.json");
        BackendInstanceFile instanceFile = instanceFileAt(file);
        instanceFile.onApplicationEvent(eventOnPort(17890));
        assertTrue(Files.exists(file));

        instanceFile.removeOwnedFile();

        assertFalse(Files.exists(file), "正常退出后实例文件应被删除");
    }

    @Test
    void 端口未确定前不写文件() throws Exception {
        Path file = tempDir.resolve("backend.json");
        instanceFileAt(file);

        assertFalse(Files.exists(file), "没有实际端口时不应写入误导启动器的文件");
    }

    private static BackendInstanceFile instanceFileAt(Path file) {
        LocalApiProperties properties = new LocalApiProperties();
        properties.setInstanceFile(file.toString());
        return new BackendInstanceFile(properties);
    }

    private static WebServerInitializedEvent eventOnPort(int port) {
        WebServer webServer = mock(WebServer.class);
        when(webServer.getPort()).thenReturn(port);
        WebServerInitializedEvent event = mock(WebServerInitializedEvent.class);
        when(event.getWebServer()).thenReturn(webServer);
        return event;
    }
}
