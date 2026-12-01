package com.elaina.search.script.doctor.probe;

import com.elaina.search.script.doctor.ScriptToolNames;
import com.elaina.search.script.doctor.generate.ScriptSandbox;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * 探查阶段的抓取工具：绑定单个任务的抓取预算与探查统计。
 *
 * 每次探查按任务 id 新建实例，任务 id 通过构造函数显式传入并在字段里固定。
 * 工具调用直接使用该字段，不依赖线程作用域，因此即使将来改为异步并发执行工具，
 * 也不会把抓取计入其他任务。
 *
 * @author elaina
 */
public final class ScriptProbeFetchTools {

    private final ScriptSandbox scriptSandbox;

    private final long taskId;

    public ScriptProbeFetchTools(ScriptSandbox scriptSandbox, long taskId) {
        if (taskId <= 0) {
            throw new IllegalArgumentException("探查抓取工具必须绑定有效的任务 id");
        }
        this.scriptSandbox = scriptSandbox;
        this.taskId = taskId;
    }

    @Tool(name = ScriptToolNames.INSPECT_PAGE, value = "读取页面结构事实：表单 action、参数名和搜索/筛选/分页链接；确认搜索入口必须用它，禁止按框架惯例猜参数（仅 GET）")
    public String inspectPage(@P("目标地址") String url) {
        if (!scriptSandbox.tryAcquireExplore(taskId)) {
            return scriptSandbox.exploreBudgetMessage();
        }
        return scriptSandbox.siteProbe(taskId).inspectPage(url);
    }

    @Tool(name = ScriptToolNames.RENDER_PAGE, value = "用本机浏览器渲染页面后读取结构：静态 HTML 看不到图片、或图片来源为空时用它，会触发懒加载（会占用一次抓取预算）")
    public String renderPage(@P("目标地址") String url) {
        if (!scriptSandbox.tryAcquireExplore(taskId)) {
            return scriptSandbox.exploreBudgetMessage();
        }
        return scriptSandbox.renderPage(taskId, url);
    }

    @Tool(name = ScriptToolNames.FETCH_PAGE, value = "抓取网页并返回可读文本（用于先观察目标站点真实结构；仅 GET，受白名单与 SSRF 限制）")
    public String fetchPage(@P("目标地址") String url) {
        if (!scriptSandbox.tryAcquireExplore(taskId)) {
            return scriptSandbox.exploreBudgetMessage();
        }
        return scriptSandbox.siteProbe(taskId).fetchPage(url);
    }

    @Tool(name = ScriptToolNames.FETCH_JSON, value = "抓取 JSON 接口并返回原文（用于观察站点接口字段；仅 GET，受白名单与 SSRF 限制）")
    public String fetchJson(@P("接口地址") String url) {
        if (!scriptSandbox.tryAcquireExplore(taskId)) {
            return scriptSandbox.exploreBudgetMessage();
        }
        return scriptSandbox.siteProbe(taskId).fetchJson(url);
    }

    @Tool(name = ScriptToolNames.POST_JSON, value = "用 POST 抓取 JSON 接口并返回原文（用于观察必须 POST 的站点接口；受白名单与 SSRF 限制）")
    public String postJson(@P("接口地址") String url, @P("JSON 请求体") String body) {
        if (!scriptSandbox.tryAcquireExplore(taskId)) {
            return scriptSandbox.exploreBudgetMessage();
        }
        return scriptSandbox.siteProbe(taskId).postJson(url, body);
    }
}
