package com.elaina.search.architecture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * 注释格式守护：Java 注释中禁止出现 HTML 排版标签。
 *
 * @author elaina
 */
class CommentStyleTest {

    private static final Pattern HTML_TAG = Pattern.compile(
            "</?(?:p|li|ul|ol|b|i|em|strong|pre|code|br|hr|span|div|table|thead|tbody|"
                    + "tr|td|th|h[1-6]|blockquote|dl|dt|dd|font|sup|sub|mark|small|"
                    + "kbd|samp|var|del|ins|q|a)\\b[^>]*>",
            Pattern.CASE_INSENSITIVE);

    @Test
    void java_comments_must_not_contain_html_tags() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            files.filter(path -> path.toString().endsWith(".java")).forEach(path -> {
                try {
                    List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
                    for (int i = 0; i < lines.size(); i++) {
                        String trimmed = lines.get(i).trim();
                        if ((trimmed.startsWith("//") || trimmed.startsWith("*")
                                || trimmed.startsWith("/*"))
                                && HTML_TAG.matcher(lines.get(i)).find()) {
                            violations.add(path + ":" + (i + 1));
                        }
                    }
                } catch (IOException e) {
                    violations.add(path + ":unreadable");
                }
            });
        }
        assertTrue(violations.isEmpty(), "Java comments contain HTML tags: " + violations);
    }
}
