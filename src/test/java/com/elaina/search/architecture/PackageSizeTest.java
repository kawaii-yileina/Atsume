package com.elaina.search.architecture;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 单包类文件上限守护：每个 Java 包最多 8 个类文件。
 */
class PackageSizeTest {

    private static final int MAX_CLASS_FILES = 8;

    @Test
    void java_packages_must_not_exceed_eight_class_files() throws IOException {
        Path sourceRoot = Path.of("src/main/java/com/elaina/search");
        Map<Path, Long> counts;
        try (var paths = Files.walk(sourceRoot)) {
            counts = paths.filter(path -> path.toString().endsWith(".java"))
                    .filter(path -> !path.getFileName().toString().equals("package-info.java"))
                    .collect(Collectors.groupingBy(Path::getParent, Collectors.counting()));
        }
        List<String> violations = new ArrayList<>();
        counts.forEach((path, count) -> {
            if (count > MAX_CLASS_FILES) {
                violations.add(path.getFileName() + "=" + count);
            }
        });
        assertTrue(violations.isEmpty(), "包内类文件超过 8 个: " + String.join(", ", violations));
    }
}
