package com.elaina.search.script.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.model.enums.ScriptVisibilityEnum;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 外部目录脚本存储（运维热修入口）：同名录覆盖内置由注册表冲突策略决定
 * 未配置目录时返回空集合。外部目录脚本视为公开（非用户归属）。
 *
 * @author elaina
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@Slf4j
@RequiredArgsConstructor
public class FileScriptStore implements ScriptStore {

    private final ScriptProperties properties;

    @Override
    public String origin() {
        return "file";
    }

    @Override
    public List<StoredScript> loadAll() {
        String dir = properties.getExternalDir();
        if (StrUtil.isBlank(dir)) {
            return List.of();
        }
        Path path = Path.of(dir);
        if (!Files.isDirectory(path)) {
            log.warn("外部脚本目录不存在，跳过: {}", path);
            return List.of();
        }
        List<StoredScript> scripts = new ArrayList<>();
        try (Stream<Path> files = Files.list(path)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".js")).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                scripts.add(new StoredScript(content, file.toString(), null, ScriptVisibilityEnum.PUBLIC));
            }
        } catch (IOException e) {
            log.warn("外部脚本目录读取失败（忽略）: {}", e.getMessage());
        }
        return scripts;
    }
}
