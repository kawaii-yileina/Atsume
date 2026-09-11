package com.elaina.search.script.skill;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.FileCopyUtils;

/**
 * classpath 技能库实现：装载 {@code classpath*:script-skills/*.md}
 *
 * @author elaina
 */
@Component
@Slf4j
public class ClasspathSkillProvider implements SkillProvider {

    private volatile Map<String, Skill> skills = Map.of();

    @PostConstruct
    public void load() {
        Map<String, Skill> map = new LinkedHashMap<>();
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:script-skills/*.md");
            for (Resource resource : resources) {
                if (!resource.isReadable()) {
                    continue;
                }
                String content = FileCopyUtils.copyToString(
                        new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
                String filename = resource.getFilename();
                if (filename == null) {
                    continue;
                }
                String name = filename.endsWith(".md")
                        ? filename.substring(0, filename.length() - 3) : filename;
                map.put(name, new Skill(name, firstTitle(content, name), content));
            }
        } catch (IOException e) {
            log.warn("技能库装载失败（忽略）: {}", e.getMessage());
        }
        this.skills = Map.copyOf(map);
        log.info("SkillProvider loaded {} skills: {}", map.size(), map.keySet());
    }

    @Override
    public List<Skill> list() {
        return skills.values().stream()
                .sorted((a, b) -> a.name().compareTo(b.name()))
                .toList();
    }

    @Override
    public Optional<Skill> get(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(skills.get(name.trim()));
    }

    private String firstTitle(String content, String fallback) {
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                return trimmed.replaceAll("^#+\\s*", "");
            }
        }
        return fallback;
    }
}
