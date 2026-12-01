package com.elaina.search.script.skill;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import com.elaina.search.config.script.ScriptProperties;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.FileCopyUtils;

/**
 * 技能库实现：装载标准 {@code SKILL.md} 与兼容的纯 Markdown 技能文件
 * 来源：
 *   classpath {@code script-skills/*.md}（纯 Markdown）
 * classpath {@code skills/<id>/SKILL.md}（标准 SKILL.md 目录布局）
 * 外部目录 {@code atsume.script.skill-dirs}（支持 {@code *.md} 与 {@code <id>/SKILL.md}）同名时以先加载者为准（classpath 优先）
 *
 * @author elaina
 */
@Component
@Slf4j
public class ClasspathSkillProvider implements SkillProvider {

    private static final String[] CLASSPATH_PATTERNS = {
            "classpath*:script-skills/*.md",
            "classpath*:skills/*/SKILL.md"
    };

    private static final String SKILL_FILE = "SKILL.md";

    private volatile Map<String, Skill> skills = Map.of();

    private volatile boolean loaded = false;

    private final List<String> externalDirs;

    public ClasspathSkillProvider() {
        this(List.of());
    }

    @Autowired
    public ClasspathSkillProvider(ScriptProperties properties) {
        this(properties.getSkillDirs());
    }

    private ClasspathSkillProvider(List<String> externalDirs) {
        this.externalDirs = externalDirs == null ? List.of() : externalDirs;
    }

    /**
     * 装载技能库。启动时不再自动执行：扫描 classpath 需要几百毫秒，
     * 只有 AI 生成脚本时才会用到，交给后台预热或第一次使用时装载。
     */
    public synchronized void load() {
        if (loaded) {
            return;
        }
        Map<String, Skill> map = new LinkedHashMap<>();
        loadClasspath(map);
        loadExternalDirs(map);
        this.skills = Map.copyOf(map);
        this.loaded = true;
        log.info("SkillProvider loaded {} skills: {}", map.size(), map.keySet());
    }

    /**
     * 启动预热：在后台把技能库装好，用户第一次用 AI 时不用等。
     */
    public void warmUp() {
        load();
    }

    private void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    @Override
    public List<Skill> list() {
        ensureLoaded();
        return skills.values().stream()
                .sorted((a, b) -> a.name().compareTo(b.name()))
                .toList();
    }

    @Override
    public Optional<Skill> get(String name) {
        if (StringUtils.isBlank(name)) {
            return Optional.empty();
        }
        ensureLoaded();
        return Optional.ofNullable(skills.get(name.trim()));
    }

    private void loadClasspath(Map<String, Skill> map) {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            for (String pattern : CLASSPATH_PATTERNS) {
                for (Resource resource : resolver.getResources(pattern)) {
                    if (!resource.isReadable()) {
                        continue;
                    }
                    String content = FileCopyUtils.copyToString(
                            new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
                    put(map, classpathFallbackName(resource), content, resource.getDescription());
                }
            }
        } catch (IOException e) {
            log.warn("classpath 技能库装载失败（忽略）: {}", e.getMessage());
        }
    }

    private void loadExternalDirs(Map<String, Skill> map) {
        for (String dir : externalDirs) {
            if (StringUtils.isBlank(dir)) {
                continue;
            }
            Path root = Path.of(dir.trim());
            if (!Files.isDirectory(root)) {
                log.warn("技能目录不存在，跳过: {}", dir);
                continue;
            }
            try (Stream<Path> stream = Files.walk(root, 2)) {
                stream.filter(Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().endsWith(".md"))
                        .forEach(path -> {
                            try {
                                String content = Files.readString(path, StandardCharsets.UTF_8);
                                put(map, fileFallbackName(path), content, path.toString());
                            } catch (IOException e) {
                                log.warn("技能文件读取失败，跳过: {}, reason={}", path, e.getMessage());
                            }
                        });
            } catch (IOException e) {
                log.warn("技能目录扫描失败，跳过: {}, reason={}", dir, e.getMessage());
            }
        }
    }

    private void put(Map<String, Skill> map, String fallbackName, String content, String location) {
        Skill skill = SkillMarkdown.parse(fallbackName, content);
        if (StringUtils.isBlank(skill.name())) {
            log.warn("技能缺少名称，跳过: {}", location);
            return;
        }
        if (map.containsKey(skill.name())) {
            log.warn("技能名冲突，保留先加载者: {}（跳过 {}）", skill.name(), location);
            return;
        }
        map.put(skill.name(), skill);
    }

    /**
     * classpath 资源回退名：{@code SKILL.md} 用其父目录名，其余用文件名（去扩展名）
     */
    private String classpathFallbackName(Resource resource) {
        String filename = resource.getFilename();
        if (StringUtils.isBlank(filename)) {
            return "";
        }
        if (SKILL_FILE.equalsIgnoreCase(filename)) {
            try {
                String path = resource.getURL().getPath();
                int lastSlash = path.lastIndexOf('/');
                String parent = lastSlash > 0 ? path.substring(0, lastSlash) : "";
                int parentSlash = parent.lastIndexOf('/');
                return parentSlash >= 0 ? parent.substring(parentSlash + 1) : parent;
            } catch (IOException e) {
                return "";
            }
        }
        return stripExtension(filename);
    }

    /**
     * 外部文件回退名：{@code SKILL.md} 用其父目录名，其余用文件名（去扩展名）
     */
    private String fileFallbackName(Path path) {
        String filename = path.getFileName().toString();
        if (SKILL_FILE.equalsIgnoreCase(filename)) {
            Path parent = path.getParent();
            return parent == null ? "" : String.valueOf(parent.getFileName());
        }
        return stripExtension(filename);
    }

    private String stripExtension(String filename) {
        return filename.endsWith(".md") ? filename.substring(0, filename.length() - 3) : filename;
    }
}
