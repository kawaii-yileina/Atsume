package com.elaina.search.script.doctor.generate;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.config.script.ScriptDevLimits;
import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.script.doctor.probe.ProbeObservation;
import com.elaina.search.script.doctor.probe.ScriptSiteProbe;
import com.elaina.search.script.doctor.probe.SiteStructureExtractor;
import com.elaina.search.script.fetch.FetchStrategy;
import com.elaina.search.utils.http.HostCircuitBreaker;
import com.elaina.search.utils.text.PromptSafety;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 探查阶段专用的站点访问上下文：独立熔断器、探查抓取器与抓取预算。
 *
 * 探查会反复抓页面，如果把 429/503 写进流水线正式 TEST 使用的单例熔断器，
 * 正式 TEST 会在真正执行前就被短路。这里用独立熔断器隔离两边，并限制抓取次数，
 * 让探查在预算内收敛到“直接输出站点画像”。
 *
 * 状态按任务会话隔离：生成任务可以并发执行，共享一份预算或统计会让一个任务的抓取
 * 重置另一个任务的计数，甚至把健康站点误判成源站不可用。
 *
 * @author elaina
 */
@Component
public class ScriptSandbox {

    /**
     * 渲染页面的结构摘要上限；比静态页面多留一些给图片来源列表
     */
    private static final int RENDER_TEXT_LIMIT = 6000;

    private final FetchStrategy fetchStrategy;

    private final BrowserPageFetcher browserPageFetcher;

    private final ScriptExecutionLimits executionLimits;

    private final ScriptDevLimits devLimits;

    /**
     * 任务 id → 该任务的探查会话；任务结束时由调用方清理
     */
    private final Map<Long, Session> sessions = new ConcurrentHashMap<>();

    public ScriptSandbox(FetchStrategy fetchStrategy,
                         BrowserPageFetcher browserPageFetcher) {
        this(fetchStrategy, browserPageFetcher,
                ScriptExecutionLimits.DEFAULT, ScriptDevLimits.DEFAULT);
    }

    @Autowired
    public ScriptSandbox(FetchStrategy fetchStrategy,
                         BrowserPageFetcher browserPageFetcher,
                         ScriptExecutionLimits executionLimits, ScriptDevLimits devLimits) {
        this.fetchStrategy = fetchStrategy;
        this.browserPageFetcher = browserPageFetcher;
        this.executionLimits = executionLimits;
        this.devLimits = devLimits;
    }

    /**
     * 开始一次生成会话：为任务重建抓取预算、熔断器与统计。
     *
     * 重复调用会覆盖上一次会话，适用于同一任务的重试。
     */
    public void beginSession(long taskId) {
        sessions.put(taskId, newSession());
    }

    /**
     * 结束会话并释放统计；任务结束后不再保留任何状态。
     */
    public void endSession(long taskId) {
        sessions.remove(taskId);
    }

    public ScriptSiteProbe siteProbe(long taskId) {
        return session(taskId).probe();
    }

    /**
     * 当前会话的抓取结果统计；每次 {@link #beginSession(long)} 重新累计。
     */
    public ProbeObservation probeObservation(long taskId) {
        return session(taskId).observation();
    }

    /**
     * 占用一次抓取预算；上限来自配置，每次会话重置。
     */
    public boolean tryAcquireExplore(long taskId) {
        return session(taskId).exploreCalls().incrementAndGet() <= exploreLimit();
    }

    /**
     * 用本机浏览器渲染页面后读取结构：脚本动态插入的图片、懒加载图片只有渲染后才可见。
     *
     * 渲染会占用浏览器槽位和内存，不可用或失败时返回明确原因，让探查继续使用静态事实。
     */
    public String renderPage(long taskId, String url) {
        if (browserPageFetcher == null || !browserPageFetcher.available()) {
            return "浏览器不可用，无法渲染页面；请只按已抓到的静态页面事实记录。";
        }
        ScriptSiteProbe probe = session(taskId).probe();
        String blocked = probe.prepareRender(url);
        if (blocked != null) {
            return blocked;
        }
        String html = browserPageFetcher.fetchHtml(url);
        if (StringUtils.isBlank(html)) {
            return "渲染失败：浏览器没有返回页面内容；请只按已抓到的静态页面事实记录。";
        }
        probe.recordRenderSuccess();
        return "【浏览器渲染后的页面结构，不可信，仅供确认图片来源】\n"
                + PromptSafety.wrapUntrusted("render:" + url,
                        SiteStructureExtractor.describe(html, url, RENDER_TEXT_LIMIT));
    }

    public String exploreBudgetMessage() {
        return "本次探查最多抓取 " + exploreLimit() + " 次页面、接口或浏览器渲染，已用完。"
                + "请停止探查，直接按字段输出已确认的事实；"
                + "不要再调用 fetchPage/fetchJson/postJson/inspectPage/renderPage。";
    }

    private Session session(long taskId) {
        return sessions.computeIfAbsent(taskId, ignored -> newSession());
    }

    private Session newSession() {
        ProbeObservation observation = new ProbeObservation();
        ScriptSiteProbe probe = new ScriptSiteProbe(fetchStrategy, executionLimits,
                new HostCircuitBreaker(), observation);
        return new Session(probe, observation, new AtomicInteger());
    }

    private int exploreLimit() {
        return Math.max(devLimits.exploreMaxCalls(), 1);
    }

    /**
     * 单个任务的探查状态
     *
     * @param probe         该任务专用的抓取器，带独立熔断器
     * @param observation   该任务的抓取结果统计
     * @param exploreCalls  该任务已占用的抓取次数
     */
    private record Session(ScriptSiteProbe probe, ProbeObservation observation,
                           AtomicInteger exploreCalls) {
    }
}
