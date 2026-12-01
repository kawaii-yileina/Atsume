package com.elaina.search.ai.runtime.spill;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 工具结果落盘测试：只清理自己创建的目录，回读分页边界安全。
 *
 * @author elaina
 */
class FileSpillStoreTest {

    private final Path base = Paths.get("target", "spill-test", UUID.randomUUID().toString());

    @AfterEach
    void cleanup() throws IOException {
        deleteRecursively(base);
    }

    @Test
    @DisplayName("未接管目录即使有超期子目录也不会被清理")
    void should_not_prune_unowned_directory() throws IOException {
        Path root = Files.createDirectories(base.resolve("user-data"));
        Path old = Files.createDirectories(root.resolve("keep-me"));
        Files.writeString(old.resolve("a.txt"), "x", StandardCharsets.UTF_8);
        markOld(old);

        new FileSpillStore(properties(root, 1));

        assertTrue(Files.exists(old), "用户目录不能被保留期清理删除");
    }

    @Test
    @DisplayName("已接管目录按保留期清理超期任务目录")
    void should_prune_expired_scope_directory() throws IOException {
        Path root = Files.createDirectories(base.resolve("spill"));
        new FileSpillStore(properties(root, 1));
        Path old = Files.createDirectories(root.resolve("123"));
        Files.writeString(old.resolve("a.txt"), "x", StandardCharsets.UTF_8);
        markOld(old);

        new FileSpillStore(properties(root, 1));

        assertFalse(Files.exists(old));
    }

    @Test
    @DisplayName("回读分页对越界偏移和非法上限做收敛")
    void should_clamp_read_bounds() throws IOException {
        Path root = Files.createDirectories(base.resolve("spill"));
        FileSpillStore store = new FileSpillStore(properties(root, 0));
        String path = store.store("1", "fetchPage", "0123456789");

        SpillReadResult first = store.read(path, -5, 0);
        assertEquals("0", first.content());
        assertEquals(1, first.nextOffset());

        SpillReadResult beyond = store.read(path, 100, 10);
        assertEquals("", beyond.content());
        assertEquals(-1, beyond.nextOffset());
    }

    @Test
    @DisplayName("读取不在落盘目录内的路径直接拒绝")
    void should_reject_path_outside_root() throws IOException {
        Path root = Files.createDirectories(base.resolve("spill"));
        FileSpillStore store = new FileSpillStore(properties(root, 0));

        assertThrows(IllegalArgumentException.class,
                () -> store.read(root.resolve("../secret.txt").toString(), 0, 10));
    }

    private SpillProperties properties(Path root, int retentionDays) {
        SpillProperties properties = new SpillProperties();
        properties.setDir(root.toString());
        properties.setRetentionDays(retentionDays);
        return properties;
    }

    private void markOld(Path path) throws IOException {
        Files.setLastModifiedTime(path,
                FileTime.from(Instant.now().minus(10, ChronoUnit.DAYS)));
    }

    private void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException ignored) {
                    // 清理测试目录失败不影响断言
                }
            });
        }
    }
}
