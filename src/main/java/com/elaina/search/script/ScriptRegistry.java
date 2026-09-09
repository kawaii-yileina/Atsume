package com.elaina.search.script;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.elaina.search.config.ScriptProperties;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.utils.JsonUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.graalvm.polyglot.Source;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.util.FileCopyUtils;

/**
 * 脚本注册中心：装载内置 + 外部目录的插件脚本，并提供统一调用入口
 * <p><b>职责边界：</b>本类只做"装载/寻址/失败计数"，不感知具体数据源语义；
 * 数据源适配（ScriptRegistry → TypedDataSource）由 A2.2 的适配器完成。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class ScriptRegistry {

    /**
     * 脚本头部元数据注释块的正则（DOTALL 支持多行 JSON）
     */
    private static final Pattern META_PATTERN =
            Pattern.compile("/\\*\\s*nexus-script\\s*(\\{.*?})\\s*\\*/", Pattern.DOTALL);

    private final ScriptProperties properties;

    private final GalleryScriptEngine engine;

    /**
     * 脚本名 → 定义（volatile 保证 reload 后立即可见）
     */
    private volatile Map<String, ScriptDefinition> definitions = Collections.emptyMap();

    /**
     * 脚本名 → 连续失败计数（A2.5 AI 诊断 diagnoseSource 的数据基础）
     */
    private final Map<String, AtomicInteger> failureCounters = new ConcurrentHashMap<>();

    /**
     * 最近一次热重载时间（管理端脚本健康记录展示）
     */
    private volatile java.time.LocalDateTime lastReloadTime;

    public ScriptRegistry(ScriptProperties properties, GalleryScriptEngine engine) {
        this.properties = properties;
        this.engine = engine;
    }

    /**
     * 启动时装载一次；单个脚本失败只跳过自身，不影响其余脚本与其他启动流程
     */
    @PostConstruct
    public void load() {
        Map<String, ScriptDefinition> map = new LinkedHashMap<>();
        loadClasspathScripts(map);
        if (properties.getExternalDir() != null && !properties.getExternalDir().isBlank()) {
            loadExternalScripts(map);
        }
        this.definitions = Collections.unmodifiableMap(map);
        this.lastReloadTime = java.time.LocalDateTime.now();
        log.info("ScriptRegistry loaded {} scripts: {}", map.size(), map.keySet());
    }

    /**
     * 热重载（管理端 /api/script/reload 与 AI 自升级入口）
     */
    public synchronized void reload() {
        load();
    }

    /**
     * 执行指定脚本的 search，并维护失败计数（成功清零）
     */
    public Map<String, Object> invokeSearch(String scriptName, String keyword, long page,
                                            Map<String, Object> opts) {
        ScriptDefinition definition = definitions.get(scriptName);
        if (definition == null) {
            throw new ScriptExecutionException("脚本不存在: " + scriptName);
        }
        try {
            Map<String, Object> result = engine.invokeSearch(definition, keyword, page, opts);
            failureCounters.remove(scriptName);
            return result;
        } catch (ScriptExecutionException e) {
            failureCounters.computeIfAbsent(scriptName, k -> new AtomicInteger()).incrementAndGet();
            throw e;
        }
    }

    /**
     * 指定脚本的连续失败次数（未失败过返回 0）
     */
    public int failureCount(String scriptName) {
        AtomicInteger counter = failureCounters.get(scriptName);
        return counter == null ? 0 : counter.get();
    }

    /**
     * 已装载脚本定义清单（A2.5 listSources 能力自描述的数据源）
     */
    public List<ScriptDefinition> getDefinitions() {
        return List.copyOf(definitions.values());
    }

    public ScriptDefinition getDefinition(String scriptName) {
        return definitions.get(scriptName);
    }

    /**
     * 装载内置脚本：classpath:scripts/*.js
     */
    private void loadClasspathScripts(Map<String, ScriptDefinition> map) {
        try {
            PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
            Resource[] resources = resolver.getResources("classpath*:scripts/*.js");
            for (Resource resource : resources) {
                if (!resource.isReadable()) {
                    continue;
                }
                String content = FileCopyUtils.copyToString(
                        new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8));
                parseAndPut(map, content, "classpath:scripts/" + resource.getFilename());
            }
        } catch (IOException e) {
            log.warn("内置脚本装载失败（忽略）: {}", e.getMessage());
        }
    }

    /**
     * 装载外部目录脚本（默认关闭；同名录覆盖内置脚本，便于运维热修）
     */
    private void loadExternalScripts(Map<String, ScriptDefinition> map) {
        Path dir = Path.of(properties.getExternalDir());
        if (!Files.isDirectory(dir)) {
            log.warn("外部脚本目录不存在，跳过: {}", dir);
            return;
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".js")).collect(Collectors.toList())) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                parseAndPut(map, content, file.toString());
            }
        } catch (IOException e) {
            log.warn("外部脚本目录读取失败（忽略）: {}", e.getMessage());
        }
    }

    /**
     * 解析元数据 + 编译缓存；元数据缺失/类型非法的脚本直接拒绝装载
     */
    private void parseAndPut(Map<String, ScriptDefinition> map, String content, String location) {
        Matcher matcher = META_PATTERN.matcher(content);
        if (!matcher.find()) {
            log.warn("脚本缺少 nexus-script 元数据头，拒绝装载: {}", location);
            return;
        }
        ScriptMeta meta = parseMeta(matcher.group(1), location);
        if (meta.getName() == null || meta.getName().isBlank()) {
            log.warn("脚本元数据缺少 name，拒绝装载: {}", location);
            return;
        }
        if (SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null) {
            log.warn("脚本 searchType 非法({})，拒绝装载: {}", meta.getSearchType(), location);
            return;
        }
        try {
            Source source = Source.newBuilder("js", content, meta.getName() + ".js")
                    .cached(true)
                    .buildLiteral();
            map.put(meta.getName(), new ScriptDefinition(meta, source, location));
            log.info("脚本装载成功: {} ({})", meta.getName(), location);
        } catch (RuntimeException e) {
            log.warn("脚本装载失败，拒绝装载: {} ({})", location, e.getMessage());
        }
    }

    private ScriptMeta parseMeta(String json, String location) {
        try {
            ScriptMeta meta = JsonUtils.fromJson(json, ScriptMeta.class);
            return meta == null ? new ScriptMeta() : meta;
        } catch (RuntimeException e) {
            log.warn("脚本元数据 JSON 解析失败，按空元数据处理: {} ({})", location, e.getMessage());
            return new ScriptMeta();
        }
    }

    /**
     * 测试与诊断辅助：当前已装载脚本名
     */
    public List<String> loadedScriptNames() {
        return new ArrayList<>(definitions.keySet());
    }

    /**
     * 最近一次（热）重载时间（管理端健康记录）
     */
    public java.time.LocalDateTime getLastReloadTime() {
        return lastReloadTime;
    }
}
