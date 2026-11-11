package com.elaina.search.script.store;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.elaina.search.model.enums.ScriptVisibilityEnum;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.FileCopyUtils;

/**
 * 内置脚本存储：classpath:scripts/*.js（内置源一律公开、无归属）
 *
 * @author elaina
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class ClasspathScriptStore implements ScriptStore {

    @Override
    public String origin() {
        return "classpath";
    }

    @Override
    public List<StoredScript> loadAll() {
        List<StoredScript> scripts = new ArrayList<>();
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:scripts/*.js");
            for (Resource resource : resources) {
                if (!resource.isReadable()) {
                    continue;
                }
                String content = FileCopyUtils.copyToString(
                        new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
                scripts.add(new StoredScript(content, "classpath:scripts/" + resource.getFilename(),
                        null, ScriptVisibilityEnum.PUBLIC));
            }
        } catch (IOException e) {
            log.warn("内置脚本装载失败（忽略）: {}", e.getMessage());
        }
        return scripts;
    }
}
