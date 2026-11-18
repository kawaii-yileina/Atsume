package com.elaina.search.script.model;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.script.store.ScriptStore;
import com.elaina.search.script.store.StoredScript;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.graalvm.polyglot.Source;
import org.springframework.stereotype.Component;

/**
 * 脚本注册中心：从可插拔的 {@link ScriptStore} 装载脚本，并作为统一调用入口
 * 职责边界：只做"装载 / 寻址 / 访问校验 / 失败计数"，不感知具体数据源语义；
 * 存储方式（内置 classpath / 外部目录 / 数据库）由 ScriptStore SPI 提供，新增存储零改本类。
 *
 * 可见性（A4.1 §9.9）：每个脚本携带归属与可见性，调用方通过 {@link SearchContext}
 * 显式传入用户身份，私有源仅归属者与管理员可访问。
 *
 * @author elaina
 */
@Component
@Slf4j
public class ScriptRegistry {

    private final GalleryScriptEngine engine;

    private final List<ScriptStore> stores;

    /**
     * 脚本名 → 已注册脚本（volatile 保证 reload 后立即可见）
     */
    private volatile Map<String, RegisteredScript> scripts = Collections.emptyMap();

    /**
     * 脚本名 → 连续失败计数（A2.5 AI 诊断 diagnoseSource 的数据基础）
     */
    private final Map<String, AtomicInteger> failureCounters = new ConcurrentHashMap<>();

    /**
     * 脚本名 → 最近一次失败时间（毫秒）：用于降级后的冷却重试，避免永久停用
     */
    private final Map<String, Long> lastFailureTimes = new ConcurrentHashMap<>();

    /**
     * 最近一次热重载时间（管理端脚本健康记录展示）
     */
    private volatile java.time.LocalDateTime lastReloadTime;

    public ScriptRegistry(GalleryScriptEngine engine, List<ScriptStore> stores) {
        this.engine = engine;
        this.stores = stores == null ? List.of() : stores;
    }

    /**
     * 启动时装载一次；单个脚本失败只跳过自身，不影响其余脚本与其他启动流程
     */
    @PostConstruct
    public void load() {
        Map<String, RegisteredScript> map = new LinkedHashMap<>();
        for (ScriptStore store : stores) {
            List<StoredScript> stored;
            try {
                stored = store.loadAll();
            } catch (RuntimeException e) {
                log.warn("脚本存储装载失败，跳过该存储, origin={}, reason={}", store.origin(), e.getMessage());
                continue;
            }
            for (StoredScript item : stored) {
                parseAndPut(map, item, store.origin());
            }
        }
        this.scripts = Collections.unmodifiableMap(map);
        // 脚本被删除或改名后，旧的失败计数一并清理，避免误伤同名新脚本
        failureCounters.keySet().retainAll(map.keySet());
        lastFailureTimes.keySet().retainAll(map.keySet());
        this.lastReloadTime = java.time.LocalDateTime.now();
        log.info("ScriptRegistry loaded {} scripts from {} stores: {}", map.size(), stores.size(), map.keySet());
    }

    /**
     * 热重载（管理端 /api/script/reload 与 AI 自升级入口）
     */
    public synchronized void reload() {
        load();
    }

    /**
     * 执行指定脚本的 search（匿名上下文，兼容旧调用）
     */
    public Map<String, Object> invokeSearch(String scriptName, String keyword, long page,
                                            Map<String, Object> opts) {
        return invokeSearch(scriptName, keyword, page, opts, SearchContext.anonymous());
    }

    /**
     * 执行指定脚本的 search（带用户上下文 + 访问校验），并维护失败计数（成功清零）
     */
    public Map<String, Object> invokeSearch(String scriptName, String keyword, long page,
                                            Map<String, Object> opts, SearchContext context) {
        RegisteredScript script = scripts.get(scriptName);
        if (script == null) {
            throw new ScriptExecutionException("脚本不存在: " + scriptName);
        }
        if (!ScriptAccessPolicy.canAccess(script, context)) {
            throw new ScriptExecutionException("无权访问脚本: " + scriptName);
        }
        try {
            Map<String, Object> result = engine.invokeSearch(script.definition(), keyword, page,
                    opts, context);
            failureCounters.remove(scriptName);
            lastFailureTimes.remove(scriptName);
            return result;
        } catch (RuntimeException e) {
            // 沙箱拒绝、引擎异常等运行时失败同样计入连续失败，供源健康分使用
            failureCounters.computeIfAbsent(scriptName, k -> new AtomicInteger()).incrementAndGet();
            lastFailureTimes.put(scriptName, System.currentTimeMillis());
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
     * 是否处于降级冷却期：连续失败达到阈值，且距离最近失败未超过冷却时长
     *
     * 冷却结束后允许再次尝试，成功一次即清零恢复，避免把源永久判死。
     *
     * @param scriptName   脚本名
     * @param threshold    连续失败阈值
     * @param cooldownMs   冷却时长（毫秒）
     */
    public boolean isCoolingDown(String scriptName, int threshold, long cooldownMs) {
        if (failureCount(scriptName) < Math.max(1, threshold)) {
            return false;
        }
        Long lastFailure = lastFailureTimes.get(scriptName);
        return lastFailure != null && System.currentTimeMillis() - lastFailure < Math.max(0, cooldownMs);
    }

    /**
     * 执行指定脚本可选的 detail(url)（图集详情），带用户访问校验
     * 脚本未实现 detail 时抛 {@link ScriptNoDetailException}（不计入失败计数）。
     */
    public Map<String, Object> invokeDetail(String scriptName, String url, SearchContext context) {
        RegisteredScript script = scripts.get(scriptName);
        if (script == null) {
            throw new ScriptExecutionException("脚本不存在: " + scriptName);
        }
        if (!ScriptAccessPolicy.canAccess(script, context)) {
            throw new ScriptExecutionException("无权访问脚本: " + scriptName);
        }
        return engine.invokeDetail(script.definition(), url, context);
    }

    /**
     * 已装载脚本定义清单（全部；管理端/AI 能力清单用）
     */
    public List<ScriptDefinition> getDefinitions() {
        return scripts.values().stream().map(RegisteredScript::definition).toList();
    }

    /**
     * 对指定上下文可见的脚本定义清单（数据源检索用）
     */
    public List<ScriptDefinition> getAccessibleDefinitions(SearchContext context) {
        return scripts.values().stream()
                .filter(script -> ScriptAccessPolicy.canAccess(script, context))
                .map(RegisteredScript::definition)
                .toList();
    }

    public ScriptDefinition getDefinition(String scriptName) {
        RegisteredScript script = scripts.get(scriptName);
        return script == null ? null : script.definition();
    }

    /**
     * 已注册脚本（含归属/可见性），管理端可见性展示用
     */
    public List<RegisteredScript> getRegisteredScripts() {
        return List.copyOf(scripts.values());
    }

    /**
     * 解析元数据 + 编译缓存；元数据缺失/类型非法的脚本直接拒绝装载；
     * 同名冲突时保留先装载者（内置优先于数据库源）
     */
    private void parseAndPut(Map<String, RegisteredScript> map, StoredScript stored, String origin) {
        ScriptMeta meta = ScriptMetaParser.parse(stored.content());
        if (meta == null) {
            log.warn("脚本缺少 nexus-script 元数据头，拒绝装载: {}", stored.location());
            return;
        }
        if (meta.getName() == null || meta.getName().isBlank()) {
            log.warn("脚本元数据缺少 name，拒绝装载: {}", stored.location());
            return;
        }
        if (SearchTypeEnum.getEnumByValue(meta.getSearchType()) == null) {
            log.warn("脚本 searchType 非法({})，拒绝装载: {}", meta.getSearchType(), stored.location());
            return;
        }
        if (map.containsKey(meta.getName())) {
            log.warn("脚本名冲突，保留先装载者: {}（跳过 {}）", meta.getName(), stored.location());
            return;
        }
        try {
            Source source = Source.newBuilder("js", stored.content(), meta.getName() + ".js")
                    .cached(true)
                    .buildLiteral();
            map.put(meta.getName(), new RegisteredScript(
                    new ScriptDefinition(meta, source, stored.location(), stored.content()),
                    stored.ownerUserId(), stored.visibility(), origin));
            log.info("脚本装载成功: {} ({})", meta.getName(), stored.location());
        } catch (RuntimeException e) {
            log.warn("脚本装载失败，拒绝装载: {} ({})", stored.location(), e.getMessage());
        }
    }

    /**
     * 测试与诊断辅助：当前已装载脚本名
     */
    public List<String> loadedScriptNames() {
        return new ArrayList<>(scripts.keySet());
    }

    /**
     * 最近一次（热）重载时间（管理端健康记录）
     */
    public java.time.LocalDateTime getLastReloadTime() {
        return lastReloadTime;
    }
}
