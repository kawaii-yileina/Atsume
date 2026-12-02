package com.elaina.search.ai.runtime.spill;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * 本地文件落盘实现：完整工具结果写到数据目录，只在上下文里保留头尾摘要和路径。
 *
 * 路径校验只允许读取落盘根目录下的文件，防止模型构造任意路径读取本地文件。
 *
 * @author elaina
 */
@Slf4j
@Component
public class FileSpillStore implements SpillStore {

    /**
     * 落盘根目录的归属标记；没有这个文件说明目录不是本组件创建的，清理时必须跳过。
     */
    private static final String MARKER_FILE = ".atsume-spill";

    private final Path root;

    private final int maxReadChars;

    private final int retentionDays;

    public FileSpillStore(SpillProperties properties, SpillLimits limits) {
        this.root = properties.resolveRoot();
        this.maxReadChars = Math.max(limits.maxReadChars(), 200);
        this.retentionDays = limits.retentionDays();
        try {
            Files.createDirectories(root);
            if (!ensureMarker()) {
                log.warn("agent spill directory not owned by atsume, retention disabled, dir={}", root);
            }
            pruneExpired();
        } catch (IOException | RuntimeException e) {
            log.warn("agent spill directory unavailable, dir={}, reason={}", root, e.getMessage());
        }
    }

    /**
     * 确认目录归本组件所有并写入标记。
     *
     * 已存在标记才算接管；目录非空又没有标记时说明用户把落盘目录指向了别处，
     * 此时不写标记、也不做保留期清理，避免误删。
     *
     * @return 目录是否可以按本组件的规则清理
     */
    private boolean ensureMarker() throws IOException {
        Path marker = root.resolve(MARKER_FILE);
        if (Files.exists(marker)) {
            return true;
        }
        try (Stream<Path> children = Files.list(root)) {
            if (children.findAny().isPresent()) {
                return false;
            }
        }
        Files.writeString(marker, "atsume agent spill directory\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        return true;
    }

    @Override
    public String store(String scope, String toolName, String content) {
        if (content == null || content.isEmpty()) {
            return null;
        }
        try {
            Path directory = root.resolve(safeSegment(scope, "default"));
            Files.createDirectories(directory);
            String fileName = System.nanoTime() + "-" + safeSegment(toolName, "tool") + ".txt";
            Path file = directory.resolve(fileName);
            Files.writeString(file, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE);
            return file.toAbsolutePath().normalize().toString();
        } catch (IOException | RuntimeException e) {
            log.warn("agent spill write failed, scope={}, tool={}, reason={}", scope, toolName, e.getMessage());
            return null;
        }
    }

    @Override
    public SpillReadResult read(String path, int offset, int limit) {
        Path file = resolveReadable(path);
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取落盘文件失败：" + e.getMessage(), e);
        }
        int total = content.length();
        int start = Math.min(Math.max(offset, 0), total);
        int size = Math.min(Math.max(limit, 1), maxReadChars);
        int end = Math.min(start + size, total);
        String slice = content.substring(start, end);
        int nextOffset = end < total ? end : -1;
        return new SpillReadResult(slice, total, nextOffset);
    }

    @Override
    public void clearScope(String scope) {
        Path directory = root.resolve(safeSegment(scope, "default"));
        deleteRecursively(directory);
    }

    /**
     * 落盘根目录，供工具提示和测试使用。
     */
    public Path root() {
        return root;
    }

    /**
     * 启动时清理超过保留期的任务目录，避免临时文件无限增长。
     */
    private void pruneExpired() {
        if (retentionDays <= 0) {
            return;
        }
        // 只清理本组件创建的目录：配置指向已有目录时，不能按修改时间误删用户数据
        if (!Files.exists(root.resolve(MARKER_FILE))) {
            log.warn("agent spill retention skipped, directory has no marker, dir={}", root);
            return;
        }
        try (Stream<Path> children = Files.list(root)) {
            children.filter(Files::isDirectory)
                    .filter(this::olderThan)
                    .forEach(this::deleteRecursively);
        } catch (IOException e) {
            log.warn("agent spill retention cleanup failed, dir={}, reason={}", root, e.getMessage());
        }
    }

    private boolean olderThan(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant().isBefore(
                    Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        } catch (IOException e) {
            return false;
        }
    }

    private void deleteRecursively(Path path) {
        if (!Files.exists(path)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder()).forEach(item -> {
                try {
                    Files.deleteIfExists(item);
                } catch (IOException e) {
                    log.warn("agent spill delete failed, path={}, reason={}", item, e.getMessage());
                }
            });
        } catch (IOException e) {
            log.warn("agent spill delete failed, path={}, reason={}", path, e.getMessage());
        }
    }

    private Path resolveReadable(String path) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("缺少落盘文件路径");
        }
        Path file = Path.of(path.trim()).toAbsolutePath().normalize();
        if (!file.startsWith(root)) {
            throw new IllegalArgumentException("只允许读取工具结果落盘目录内的文件");
        }
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("落盘文件不存在：" + file);
        }
        return file;
    }

    /**
     * 生成安全文件名片段：只保留字母、数字、下划线和短横线。
     */
    private String safeSegment(String value, String fallback) {
        if (StringUtils.isBlank(value)) {
            return fallback;
        }
        String safe = value.replaceAll("[^A-Za-z0-9_-]", "_");
        return safe.isBlank() ? fallback : safe.length() > 40 ? safe.substring(0, 40) : safe;
    }
}
