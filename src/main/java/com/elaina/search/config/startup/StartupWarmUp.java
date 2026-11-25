package com.elaina.search.config.startup;

import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.quality.health.SourceHealthTracker;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.skill.ClasspathSkillProvider;
import com.elaina.search.service.egress.EgressAllowlistService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动完成后的后台预热。
 *
 * 脚本引擎、技能库、LLM 配置和出网白名单都只在搜索或 AI 工坊里用到，
 * 却会在启动时做类加载、扫描 classpath 或查库，拖慢本地服务的就绪时间。
 * 这里把它们改成第一次使用时初始化，并在 Tomcat 已经可以接受请求之后，
 * 用一条低优先级后台线程补上预热，这样既不阻塞启动，也不会让用户第一次搜索多等。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class StartupWarmUp {

    private final GalleryScriptEngine scriptEngine;

    private final ClasspathSkillProvider skillProvider;

    private final LlmProviderRegistry llmProviderRegistry;

    private final SourceHealthTracker sourceHealthTracker;

    private final EgressAllowlistService egressAllowlistService;

    /**
     * 必须等应用真正就绪后再开始：预热需要的数据库连接和 Tomcat 都已可用。
     * 单独线程执行，不占用请求线程，也不影响关窗退出（daemon）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void scheduleWarmUp() {
        Thread thread = new Thread(this::warmUpAll, "startup-warmup");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    void warmUpAll() {
        long startedAt = System.nanoTime();
        // 搜索链路优先：白名单和来源健康直接参与第一次搜索。
        warm("出网白名单", egressAllowlistService::warmUp);
        warm("来源健康", sourceHealthTracker::warmUp);
        warm("脚本引擎", scriptEngine::warmUp);
        // AI 相关排在后面，用户打开工坊前通常已经完成。
        warm("技能库", skillProvider::warmUp);
        warm("LLM 配置", llmProviderRegistry::warmUp);
        log.info("启动预热完成，耗时 {}ms", (System.nanoTime() - startedAt) / 1_000_000);
    }

    private void warm(String name, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            // 预热失败只影响第一次使用的等待时间，不能影响主流程。
            log.warn("启动预热失败（{}）：{}", name, e.getMessage());
        }
    }
}
