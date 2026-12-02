package com.elaina.search.script.engine;
import com.elaina.search.script.CredentialHosts;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;
import com.elaina.search.script.model.ScriptDefinition;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.config.script.ScriptExecutionLimits;
import com.elaina.search.config.script.ScriptLimits;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.datasource.web.browser.BrowserPageFetcher;
import com.elaina.search.model.captcha.CaptchaChallengeCollector;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.service.egress.EgressAllowlistService;
import com.elaina.search.service.script.ScriptCredentialService;
import com.elaina.search.utils.text.JsonUtils;
import com.elaina.search.utils.http.egress.EgressTransport;
import com.elaina.search.utils.http.egress.OkHttpEgressTransport;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.graalvm.polyglot.*;
import org.graalvm.polyglot.io.IOAccess;
import org.springframework.stereotype.Component;

/**
 * 脚本沙箱执行引擎（GraalJS）
 * 沙箱策略（纵深防御）：
 *  HostAccess.EXPLICIT：仅允许访问显式标注 {@code @HostAccess.Export} 的主机方法
 *       （即 {@link ScriptHttpClient} 与 {@link ScriptConsole}），其余宿主一律不可见
 *   allowHostClassLookup = false：JS 侧无法加载任何 Java 类（java/Packages 不可用）
 *   IO/Native/Process/Polyglot 全关：无文件、无命令、无跨语言逃逸
 *   ResourceLimits.statementLimit：语句数超限即抛 PolyglotException（防死循环）
 *   独立线程池 + 超时 context.interrupt：语句计数管不住的原生阻塞也能掐断
 *   每次执行独立 Context：脚本无跨请求状态，异常上下文随 Context 一并销毁
 *
 *
 * @author elaina
 */
@Component
@Slf4j
public class GalleryScriptEngine {

    /**
     * 沙箱 polyfill：AI 生成的脚本习惯浏览器环境，沙箱没有 URL 构造器与 fetch。
     * 1) URL：纯 JS 解析实现（hostname/origin/resolve/toString，支持 hostname 赋值）；
     * 2) fetch：包装到 http.get（自动继承出网白名单、SSRF、重定向、频控等安全管控）。
     */
    private static final String SANDBOX_PRELUDE_JS = """
            (function () {
                if (typeof globalThis.URL !== 'function') {
                    function nxParse(url) {
                        var s = String(url);
                        var hashIdx = s.indexOf('#');
                        var hash = hashIdx >= 0 ? s.slice(hashIdx) : '';
                        var noHash = hashIdx >= 0 ? s.slice(0, hashIdx) : s;
                        var qIdx = noHash.indexOf('?');
                        var search = qIdx >= 0 ? noHash.slice(qIdx) : '';
                        var pathAnd = qIdx >= 0 ? noHash.slice(0, qIdx) : noHash;
                        var schemeEnd = pathAnd.indexOf('://');
                        if (schemeEnd < 0) { throw new TypeError('Invalid URL: ' + url); }
                        var scheme = pathAnd.slice(0, schemeEnd + 1).toLowerCase();
                        var rest = pathAnd.slice(schemeEnd + 3);
                        var slash = rest.indexOf('/');
                        var authority = slash >= 0 ? rest.slice(0, slash) : rest;
                        var path = slash >= 0 ? rest.slice(slash) : '/';
                        var at = authority.lastIndexOf('@');
                        var userinfo = at >= 0 ? authority.slice(0, at) : '';
                        var hostport = at >= 0 ? authority.slice(at + 1) : authority;
                        var host = hostport;
                        var port = '';
                        var colon = hostport.lastIndexOf(':');
                        if (colon >= 0) {
                            var portPart = hostport.slice(colon + 1);
                            if (portPart !== '' && !isNaN(Number(portPart))) {
                                host = hostport.slice(0, colon);
                                port = portPart;
                            }
                        }
                        host = host.toLowerCase();
                        return {
                            protocol: scheme, username: userinfo, hostname: host, port: port,
                            host: port ? host + ':' + port : host,
                            origin: scheme + '//' + (port ? host + ':' + port : host),
                            authority: (userinfo ? userinfo + '@' : '') + (port ? host + ':' + port : host),
                            pathname: path || '/', search: search, hash: hash
                        };
                    }
                    function nxIsAbsolute(s) {
                        var m = String(s).indexOf('://');
                        return m > 0 && String(s).slice(0, m).indexOf('/') < 0;
                    }
                    function nxResolve(url, base) {
                        var s = String(url);
                        if (nxIsAbsolute(s)) { return s; }
                        var b = (base !== undefined && base !== null)
                                ? (typeof base === 'object' ? base : nxParse(String(base))) : null;
                        if (b === null) { throw new TypeError('Invalid base URL for relative: ' + url); }
                        if (s.charAt(0) === '/') { return b.origin + s; }
                        if (s.charAt(0) === '?') { return b.origin + b.pathname + s; }
                        if (s.charAt(0) === '#') { return b.origin + b.pathname + b.search + s; }
                        var dir = b.pathname.slice(0, b.pathname.lastIndexOf('/') + 1) || '/';
                        return b.origin + dir + s;
                    }
                    function AtsumeURL(url, base) {
                        var p = nxParse(nxResolve(url, base));
                        this._protocol = p.protocol;
                        this._username = p.username;
                        this._hostname = p.hostname;
                        this._port = p.port;
                        this._authority = p.authority;
                        this._pathname = p.pathname;
                        this._search = p.search;
                        this._hash = p.hash;
                        this.host = p.host;
                        this.origin = p.origin;
                        this.pathname = p.pathname;
                        this.search = p.search;
                        this.hash = p.hash;
                        this._rebuild();
                    }
                    AtsumeURL.prototype._rebuild = function () {
                        this.href = this._protocol + '//' + this._authority
                            + this._pathname + this._search + this._hash;
                    };
                    Object.defineProperty(AtsumeURL.prototype, 'protocol', {
                        get: function () { return this._protocol; }
                    });
                    Object.defineProperty(AtsumeURL.prototype, 'hostname', {
                        get: function () { return this._hostname; },
                        set: function (v) {
                            this._hostname = String(v).toLowerCase();
                            this._authority = (this._username ? this._username + '@' : '')
                                + (this._port ? this._hostname + ':' + this._port : this._hostname);
                            this.host = this._port ? this._hostname + ':' + this._port : this._hostname;
                            this._rebuild();
                        }
                    });
                    AtsumeURL.prototype.toString = function () { return this.href; };
                    AtsumeURL.prototype.toJSON = function () { return this.href; };
                    globalThis.URL = AtsumeURL;
                }
                if (typeof globalThis.fetch !== 'function') {
                    globalThis.fetch = function (url, init) {
                        init = init || {};
                        var method = String(init.method || 'GET').toUpperCase();
                        var headers = init.headers || null;
                        var raw;
                        if (method === 'POST') {
                            var body = init.body == null ? '' : String(init.body);
                            var isJson = false;
                            if (headers) {
                                for (var key in headers) {
                                    if (String(key).toLowerCase() === 'content-type'
                                            && String(headers[key]).toLowerCase().indexOf('json') >= 0) {
                                        isJson = true;
                                        break;
                                    }
                                }
                            }
                            raw = isJson ? http.postJson(url, body, headers)
                                    : http.post(url, body, headers);
                        } else if (method === 'GET') {
                            raw = http.get(url, headers);
                        } else {
                            return Promise.reject(new TypeError(
                                    'fetch 只支持 GET/POST，收到: ' + method));
                        }
                        var parsed = JSON.parse(raw);
                        return Promise.resolve({
                            ok: parsed.status >= 200 && parsed.status < 300,
                            status: parsed.status,
                            headers: parsed.headers || {},
                            text: function () { return Promise.resolve(parsed.body == null ? '' : parsed.body); },
                            json: function () { return Promise.resolve(JSON.parse(parsed.body == null ? 'null' : parsed.body)); }
                        });
                    };
                }
            })();
            """;

    /**
     * 共享 Engine：JS 优化编译结果跨 Context 复用，显著降低重复执行成本。
     *
     * 构建 Engine 要加载 Truffle 相关类，实测约 130ms；第一次访问 "js" bindings
     * 还会触发 JS 语言初始化，约 250ms。这两笔都是一次性成本，如果放在启动路径上
     * 会拖慢后端就绪，放在第一次搜索上会让用户多等半秒，所以改成懒初始化，
     * 由 {@link #warmUp()} 在后台提前付掉。
     */
    private volatile Engine sharedEngine;

    /**
     * 沙箱执行专用线程池（与业务线程隔离；单线程内串行执行可安全 interrupt）
     *
     * 不能再用无界 cached pool：脚本会阻塞在最长 10 秒的 HTTP 请求上，
     * 恶意脚本或异常流量可以让线程数无限增长，最终拖垮整个后端。
     */
    private static final int SANDBOX_CORE_THREADS = 4;

    private static final int SANDBOX_MAX_THREADS = 12;

    private static final int SANDBOX_QUEUE_CAPACITY = 64;

    private final ExecutorService sandboxExecutor = new ThreadPoolExecutor(
            SANDBOX_CORE_THREADS, SANDBOX_MAX_THREADS, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(SANDBOX_QUEUE_CAPACITY),
            r -> {
                Thread thread = new Thread(r, "script-sandbox");
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());

    private final ScriptProperties properties;

    private final ScriptExecutionLimits limits;

    /**
     * 出网护栏（限速 + 缓存）：引擎级共享，对同一主机的所有脚本执行统一限速
     */
    private final ScriptEgressGuard egressGuard;

    /**
     * 共享出网传输层：客户端会被复用，per-execution 的请求计数/限速仍在
     * 共享出网传输层：请求计数/限速仍在 {@link ScriptHttpClient} 实例内维护。
     */
    private final EgressTransport injectedTransport;

    private volatile EgressTransport transport;

    private final BrowserPageFetcher browserPageFetcher;

    private final ScriptCookieStore cookieStore;

    private final EgressAllowlistService egressAllowlist;

    private final ScriptCredentialService credentialService;

    public GalleryScriptEngine(ScriptProperties properties) {
        this(properties, null, null, null, ScriptExecutionLimits.DEFAULT);
    }

    public GalleryScriptEngine(ScriptProperties properties, BrowserPageFetcher browserPageFetcher,
                               ScriptCookieStore cookieStore,
                               EgressAllowlistService egressAllowlist) {
        this(properties, browserPageFetcher, cookieStore, egressAllowlist,
                ScriptExecutionLimits.DEFAULT);
    }

    public GalleryScriptEngine(ScriptProperties properties, BrowserPageFetcher browserPageFetcher,
                               ScriptCookieStore cookieStore, EgressAllowlistService egressAllowlist,
                               ScriptExecutionLimits limits) {
        this(properties, browserPageFetcher, cookieStore, egressAllowlist, limits,
                null, null, null);
    }

    @Autowired
    public GalleryScriptEngine(ScriptProperties properties, BrowserPageFetcher browserPageFetcher,
                               ScriptCookieStore cookieStore,
                               EgressAllowlistService egressAllowlist,
                               ScriptCredentialService credentialService,
                               AtsumeCacheManager cacheManager) {
        this(properties, browserPageFetcher, cookieStore, egressAllowlist,
                ScriptExecutionLimits.DEFAULT, credentialService, null, cacheManager);
    }

    GalleryScriptEngine(ScriptProperties properties, BrowserPageFetcher browserPageFetcher,
                        ScriptCookieStore cookieStore, EgressAllowlistService egressAllowlist,
                        ScriptCredentialService credentialService, EgressTransport transport) {
        this(properties, browserPageFetcher, cookieStore, egressAllowlist,
                ScriptExecutionLimits.DEFAULT, credentialService, transport, null);
    }

    /**
     * 全参构造器：生产环境由 Spring 注入共享缓存管理器，测试可以注入出网层和自定义限制。
     * 未注入管理器时创建独立实例，只用于测试。
     */
    GalleryScriptEngine(ScriptProperties properties, BrowserPageFetcher browserPageFetcher,
                        ScriptCookieStore cookieStore, EgressAllowlistService egressAllowlist,
                        ScriptExecutionLimits limits, ScriptCredentialService credentialService,
                        EgressTransport transport, AtsumeCacheManager cacheManager) {
        this.properties = properties;
        this.limits = limits;
        this.browserPageFetcher = browserPageFetcher;
        this.cookieStore = cookieStore;
        this.egressAllowlist = egressAllowlist;
        this.credentialService = credentialService;
        // 测试构造器不注入管理器时使用独立实例；生产环境由 Spring 注入共享单例。
        AtsumeCacheManager effectiveCacheManager =
                cacheManager == null ? new AtsumeCacheManager() : cacheManager;
        this.egressGuard = new ScriptEgressGuard(effectiveCacheManager, limits);
        // 真正构建传输层会加载 TLS/代理相关类；启动阶段不搜索就先不建，
        // 交给后台预热或第一次脚本执行。
        this.injectedTransport = transport;
    }

    /**
     * 启动预热：在后台把一次性成本先付掉，第一次搜索不用再等。
     *
     * 1) 共享出网传输层会加载 TLS/代理相关类；
     * 2) 构建共享 Engine；
     * 3) 用同一个 Engine 建一个一次性沙箱上下文并执行沙箱前缀，触发 JS 语言初始化和
     *    前缀编译。之后每次真正执行脚本只需要 0～2ms 建上下文。
     * 预热上下文用完立即关闭，不保留任何脚本状态。
     */
    public void warmUp() {
        long startedAt = System.nanoTime();
        transport();
        long clientReadyAt = System.nanoTime();
        try (Context context = Context.newBuilder("js").engine(engine()).build()){
            context.getBindings("js");
            context.eval("js", "1+1");
        }
        try (Context ignored = newSandboxContext(null, SearchContext.empty())) {
            // 构造过程本身就是要预热的开销，不需要再执行脚本
        }
        log.info("脚本引擎预热完成：HTTP 客户端 {}ms，引擎与 JS 运行时 {}ms",
                (clientReadyAt - startedAt) / 1_000_000,
                (System.nanoTime() - clientReadyAt) / 1_000_000);
    }

    /**
     * 共享引擎懒初始化。
     *
     * 后台预热和搜索请求可能同时到达，用双重检查锁保证只构建一个实例；
     * polyglot Engine 构建完成后可被多线程共享。
     */
    private Engine engine() {
        Engine current = sharedEngine;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = sharedEngine;
            if (current == null) {
                current = Engine.newBuilder()
                        .option("engine.WarnInterpreterOnly", "false")
                        .build();
                sharedEngine = current;
            }
            return current;
        }
    }

    /**
     * 共享传输层延迟创建；测试构造器注入的实例直接复用。
     */
    private EgressTransport transport() {
        EgressTransport current = transport;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = transport;
            if (current == null) {
                current = injectedTransport != null
                        ? injectedTransport : buildTransport(properties);
                transport = current;
            }
            return current;
        }
    }

    private EgressTransport buildTransport(ScriptProperties properties) {
        // 出站代理：跟随系统 / 直连 / 手动，三种模式统一由 SafeHttpClientFactory 决定；
        // DNS 固定也在同一层，保证校验和连接使用同一次解析结果。
        log.info("script http outbound proxy mode={}, host={}:{}, bypass={}",
                properties.getProxyMode(), properties.getProxyHost(),
                properties.getProxyPort(), ScriptLimits.PROXY_BYPASS_HOSTS);
        return OkHttpEgressTransport.forRequests(
                limits.httpTimeoutMillis(),
                properties.getProxyMode(),
                properties.getProxyHost(),
                properties.getProxyPort(),
                ScriptLimits.PROXY_BYPASS_HOSTS);
    }

    /**
     * 执行脚本的 search(keyword, page, opts) 函数，返回受控转换后的 Java 结果
     *
     * @param definition 脚本定义（编译缓存）
     * @param keyword    搜索关键词
     * @param page       页码（从 1 开始）
     * @param opts       可选参数（如用户提供的登录凭据；可为 null）
     * @return 脚本返回对象转成的 Map（约定含 items 数组）
     */
    public Map<String, Object> invokeSearch(ScriptDefinition definition, String keyword, long page,
                                            Map<String, Object> opts, SearchContext searchContext) {
        return invokeSearch(definition, keyword, page, opts, searchContext, null);
    }

    /**
     * 执行 search，并把本次请求的 HTTP 证据写入 evidence
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> invokeSearch(ScriptDefinition definition, String keyword, long page,
                                            Map<String, Object> opts, SearchContext searchContext,
                                            ScriptHttpEvidence evidence) {
        Object result = runInSandbox(definition, searchContext, evidence, context -> {
            // 以 JSON 为桥接：Map → JSON → 原生 JS 对象，
            // 避免 Map 宿主对象属性访问语义差异（opts.tag 在 Map 上取不到）
            Value optsValue = toJsValue(context, opts);
            return callJsFunctionAwaiting(context, "search", keyword, page, optsValue);
        });
        if (!(result instanceof Map)) {
            throw new ScriptExecutionException("脚本 search 必须返回对象（含 items 数组）");
        }
        return (Map<String, Object>) result;
    }

    /**
     * 调用沙箱内全局函数并等待其完成：
     * AI 生成的脚本常返回 Promise（异步风格），Graal 值直接转 Java 只会得到空壳对象，
     * 这里通过 JS 桥接代码注册 then 回调，eval 结束时微任务队列排空后从全局变量取结果。
     */
    private Object callJsFunctionAwaiting(Context context, String fnName, Object... args) {
        Value bindings = context.getBindings("js");
        Value fn = bindings.getMember(fnName);
        if (fn == null || !fn.canExecute()) {
            throw new ScriptExecutionException("脚本缺少可执行的 " + fnName + " 函数");
        }
        StringBuilder bridge = new StringBuilder(
                "var __atsumeResult = null, __atsumeError = null; try { var __atsumeRaw = ");
        bridge.append(fnName).append("(");
        for (int i = 0; i < args.length; i++) {
            bindings.putMember("__atsumeArg" + i, args[i]);
            if (i > 0) {
                bridge.append(", ");
            }
            bridge.append("__atsumeArg").append(i);
        }
        bridge.append("); if (__atsumeRaw && typeof __atsumeRaw.then === 'function') {")
                .append("__atsumeRaw.then(function (v) { __atsumeResult = v; }, ")
                .append("function (e) { __atsumeError = String(e && (e.message || e)); });")
                .append("} else { __atsumeResult = __atsumeRaw; }")
                .append("} catch (e) { __atsumeError = String(e && (e.message || e)); }");
        context.eval("js", bridge.toString());
        Value errorValue = bindings.getMember("__atsumeError");
        if (errorValue != null && !errorValue.isNull()) {
            throw new ScriptExecutionException(
                    "脚本 " + fnName + " 执行失败: " + errorValue.as(String.class));
        }
        Value resultValue = bindings.getMember("__atsumeResult");
        if (resultValue == null || resultValue.isNull()) {
            throw new ScriptExecutionException(
                    "脚本 " + fnName + " 未返回结果（返回了未完成的 Promise？）");
        }
        return JsValues.toJava(resultValue);
    }

    /**
     * 执行脚本可选的 detail(url) 函数（图集详情：由脚本自行解析站点内页结构）
 * 脚本未实现时抛 {@link ScriptNoDetailException}，调用方据此回退通用解析。
     * 带用户上下文：凭据 Cookie 注入沙箱，pixiv 等需登录源才能取详情。
     *
     * @param definition    脚本定义（编译缓存）
     * @param url           图集/专栏页地址
     * @param searchContext 用户上下文（可为 anonymous）
     * @return 脚本返回对象（约定含 items 数组，可选 title/cover）
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> invokeDetail(ScriptDefinition definition, String url,
                                            SearchContext searchContext) {
        return invokeDetail(definition, url, searchContext, null);
    }

    /**
     * 执行 detail，并把本次请求的 HTTP 证据写入 evidence
     */
    public Map<String, Object> invokeDetail(ScriptDefinition definition, String url,
                                            SearchContext searchContext,
                                            ScriptHttpEvidence evidence) {
        Object result = runInSandbox(definition, searchContext, evidence, context -> {
            Value fn = context.getBindings("js").getMember("detail");
            if (fn == null || !fn.canExecute()) {
                throw new ScriptNoDetailException(definition.meta().getName());
            }
            return callJsFunctionAwaiting(context, "detail", url);
        });
        if (!(result instanceof Map)) {
            throw new ScriptExecutionException("脚本 detail 必须返回对象（含 items 数组）");
        }
        return (Map<String, Object>) result;
    }

    private Value toJsValue(Context context, Map<String, Object> opts) {
        if (opts == null || opts.isEmpty()) {
            return null;
        }
        return context.eval("js", "JSON.parse").execute(JsonUtils.toJson(opts));
    }

    /**
     * 沙箱内执行一次动作：每次独立 Context（脚本无跨请求状态），
     * 统一超时中断 / 资源超限 / 异常分类包装
     */
    private Object runInSandbox(ScriptDefinition definition, SandboxTask task) {
        return runInSandbox(definition, SearchContext.empty(), null, task);
    }

    private Object runInSandbox(ScriptDefinition definition, SearchContext searchContext,
                                SandboxTask task) {
        return runInSandbox(definition, searchContext, null, task);
    }

    private Object runInSandbox(ScriptDefinition definition, SearchContext searchContext,
                                ScriptHttpEvidence evidence, SandboxTask task) {
        if (!properties.isEnabled()) {
            throw new ScriptExecutionException("脚本功能已禁用");
        }
        AtomicReference<Context> contextRef = new AtomicReference<>();
        Future<Object> future;
        try {
            future = sandboxExecutor.submit(() -> {
                try (Context context = newSandboxContext(definition, searchContext, evidence)) {
                    contextRef.set(context);
                    // 编译缓存 Source 在独立 Context 中求值（无跨请求状态）
                    context.eval(definition.source());
                    return task.run(context);
                }
            });
        } catch (RejectedExecutionException e) {
            // 队列满时快速失败，交给上层提示“稍后再试”，不能无限堆积任务。
            throw new ScriptExecutionException("脚本执行队列已满，请稍后再试", e);
        }
        // 放到专用沙箱线程池执行，主线程只等结果；脚本死循环或阻塞不会占住任务线程。
        try {
            return future.get(limits.timeoutMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // 超时兜底：中断沙箱线程上的脚本执行
            Context running = contextRef.get();
            if (running != null) {
                try {
                    running.interrupt(Duration.ZERO);
                } catch (TimeoutException confirmTimeout) {
                    // 取消确认超时：脚本线程可能卡在原生调用，由线程池复用策略兜底
                    log.warn("脚本中断确认超时: {}", definition.meta().getName());
                }
            }
            throw new ScriptExecutionException("脚本执行超时（"
                    + limits.timeoutMillis() + "ms）: " + definition.meta().getName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ScriptExecutionException("脚本执行被中断", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof ScriptExecutionException scriptError) {
                throw scriptError;
            }
            if (cause instanceof PolyglotException polyglotError) {
                // 语句数限制触发时 PolyglotException 以 cancelled 形态出现，必须先判资源超限
                if (polyglotError.isResourceExhausted()) {
                    throw new ScriptExecutionException("脚本语句数超限（疑似死循环）: "
                            + definition.meta().getName(), polyglotError);
                }
                if (polyglotError.isCancelled()) {
                    throw new ScriptExecutionException("脚本执行超时被取消: " + definition.meta().getName(),
                            polyglotError);
                }
                throw new ScriptExecutionException("脚本运行错误: " + polyglotError.getMessage(), polyglotError);
            }
            throw new ScriptExecutionException("脚本执行失败: " + cause.getMessage(), cause);
        }
    }

    /**
     * 沙箱内待执行动作（Context 已求值脚本原文）
     */
    @FunctionalInterface
    private interface SandboxTask {
        Object run(Context context);
    }

    /**
     * 按脚本原文直接执行（A4.1 测试器用）：内容即时编译，不经过注册表
     *
     * @param scriptName 脚本名（仅用于错误信息与 Source 名）
     * @param content    脚本全文
     * @param keyword    搜索关键词
     * @param page       页码
     * @param opts       可选参数
     * @return 脚本返回对象
     */
    public Map<String, Object> invokeSearch(String scriptName, String content, String keyword,
                                            long page, Map<String, Object> opts) {
        return invokeSearch(scriptName, content, keyword, page, opts, null);
    }

    /**
     * 直接执行脚本原文的 search，并收集 HTTP 证据
     */
    public Map<String, Object> invokeSearch(String scriptName, String content, String keyword,
                                            long page, Map<String, Object> opts,
                                            ScriptHttpEvidence evidence) {
        return invokeSearch(buildDefinition(scriptName, content), keyword, page, opts,
                SearchContext.empty(), evidence);
    }

    /**
     * 直接执行脚本原文的 detail(url)，用于脚本工坊试跑详情/播放解析。
     */
    public Map<String, Object> invokeDetail(String scriptName, String content, String url) {
        return invokeDetail(scriptName, content, url, null);
    }

    /**
     * 直接执行脚本原文的 detail(url)，并收集 HTTP 证据
     */
    public Map<String, Object> invokeDetail(String scriptName, String content, String url,
                                            ScriptHttpEvidence evidence) {
        return invokeDetail(buildDefinition(scriptName, content), url, SearchContext.empty(),
                evidence);
    }

    private ScriptDefinition buildDefinition(String scriptName, String content) {
        Source source;
        try {
            source = Source.newBuilder("js", content, scriptName + ".js")
                    .cached(true)
                    .buildLiteral();
        } catch (RuntimeException e) {
            throw new ScriptExecutionException("脚本编译失败: " + e.getMessage(), e);
        }
        ScriptMeta meta = ScriptMetaParser.parse(content);
        if (meta == null) {
            // 兜底：元数据缺失/非法时至少带名字，保证测试路径也能按 meta.allowedHosts 出网
            meta = new ScriptMeta();
        }
        meta.setName(scriptName);
        return new ScriptDefinition(meta, source, "test:" + scriptName, content);
    }

    /**
     * 构造一次性沙箱 Context（执行完毕随 try-with-resources 关闭释放），
     * 注入受限主机对象 http/console，并施加语句数资源限制
     */
    private Context newSandboxContext(ScriptDefinition definition, SearchContext searchContext) {
        return newSandboxContext(definition, searchContext, null);
    }

    private Context newSandboxContext(ScriptDefinition definition, SearchContext searchContext,
                                      ScriptHttpEvidence evidence) {
        Context.Builder builder = Context.newBuilder("js")
                .engine(engine())
                // 仅允许访问显式 @HostAccess.Export 的主机方法
                .allowHostAccess(HostAccess.EXPLICIT)
                // 禁止加载任何 Java 类（java/Packages 全部不可用）
                .allowHostClassLookup(clazz -> false)
                // 文件/进程/原生接口/跨语言逃逸全部关闭
                .allowIO(IOAccess.NONE)
                .allowCreateProcess(false)
                .allowNativeAccess(false)
                .allowPolyglotAccess(PolyglotAccess.NONE)
                // 语句数限制：死循环/资源耗尽在引擎层被拦截
                .resourceLimits(ResourceLimits.newBuilder()
                        .statementLimit(limits.statementLimit(), null)
                        .build());
        Context context = builder.build();
        Value bindings = context.getBindings("js");
        // 出网白名单 = 全局默认合并脚本自身声明的 allowedHosts（新源脚本据此访问目标站点），SSRF 仍拦截内网
        List<String> scriptAllowedHosts = definition == null || definition.meta() == null
                ? List.of() : definition.meta().getAllowedHosts();
        String sourceName = definition == null || definition.meta() == null
                ? "script" : definition.meta().getName();
        CaptchaChallengeCollector challengeCollector = searchContext == null
                ? null : searchContext.challenges();
        // 本机凭据注入：按脚本声明的 allowedHosts 逐个查凭据（如 pixiv Cookie），
        // 命中的凭据作为该脚本本次执行的 Cookie 注入 http.get（图片代理同源同凭据）。
        // 按主机注入凭据：脚本声明多个 allowedHosts 时，只有目标主机对应的 Cookie 才会发送。
        //
        // 草稿脚本（AI 工坊生成/试跑，location 固定为 test:开头）一律匿名执行：
        // 试跑发生在用户点“应用”之前，不能让未审核的脚本接触已保存的登录态。
        // 否则被提示词注入的脚本可以先读取私有页面，再外传到自己的域名。
        boolean draft = isDraftDefinition(definition);
        Map<String, String> credentials = draft ? Map.of() : resolveCredentials(definition);
        // 人机验证得到的 Cookie 和持久浏览器 profile 同样属于登录态，草稿阶段一并关闭。
        ScriptCookieStore effectiveCookieStore = draft ? null : cookieStore;
        BrowserPageFetcher effectiveBrowser = draft ? null : browserPageFetcher;
        if (draft && credentialService != null) {
            log.debug("draft script executes without credentials, name={}", sourceName);
        }
        bindings.putMember("http", new ScriptHttpClient(properties, egressGuard, transport(),
                scriptAllowedHosts, effectiveBrowser, sourceName, challengeCollector,
                effectiveCookieStore, egressAllowlist, credentials,
                definition == null || definition.meta() == null ? List.of()
                        : definition.meta().getChallengeIgnoreSelectors(),
                definition == null || definition.meta() == null ? List.of()
                        : definition.meta().getChallengeIgnoreText(),
                evidence, limits));
        // 浏览器渲染按需使用，地址同样受 allowedHosts 与 SSRF 校验约束；
        // 只在静态 HTML 拿不到视频地址时调用，避免每次搜索都启动 Chrome。
        // 草稿脚本传 null：ScriptBrowser 会返回空串，不会使用带登录态的持久 profile。
        bindings.putMember("browser", new ScriptBrowser(effectiveBrowser, scriptAllowedHosts,
                definition == null || definition.meta() == null ? List.of()
                        : definition.meta().getChallengeIgnoreSelectors(),
                definition == null || definition.meta() == null ? List.of()
                        : definition.meta().getChallengeIgnoreText(),
                challengeCollector, sourceName));
        bindings.putMember("console", new ScriptConsole());
        // 沙箱 polyfill：URL 构造器 + fetch（AI 生成脚本按浏览器习惯编写）
        context.eval("js", SANDBOX_PRELUDE_JS);
        return context;
    }

    /**
     * 按脚本 allowedHosts 收集本机已存凭据（AES 加密存储，按需解密）。
     *
     * 返回“凭据主机 → Cookie 映射”，由 ScriptHttpClient 在每次请求时按目标主机筛选；
     * 不能取第一个命中的凭据注入整次执行，否则脚本访问第三方站点会带走登录态。
     */
    private Map<String, String> resolveCredentials(ScriptDefinition definition) {
        if (credentialService == null
                || definition == null || definition.meta() == null) {
            return Map.of();
        }
        List<String> hosts = definition.meta().getAllowedHosts();
        if (hosts == null) {
            return Map.of();
        }
        Map<String, String> resolved = new LinkedHashMap<>();
        for (String host : hosts) {
            String normalizedHost = CredentialHosts.normalize(host);
            if (normalizedHost == null) {
                continue;
            }
            try {
                String credential = credentialService.getCredential(normalizedHost);
                if (credential != null && !credential.isBlank()) {
                    resolved.put(normalizedHost, credential);
                }
            } catch (RuntimeException e) {
                log.warn("读取本机凭据失败, host={}, reason={}",
                        normalizedHost, e.getMessage());
            }
        }
        return Map.copyOf(resolved);
    }

    /**
     * 是否为未应用的草稿脚本（AI 工坊生成/试跑）。
     *
     * {@link #buildDefinition(String, String)} 会用 {@code test:} 前缀标记临时脚本；
     * 注册表里的脚本使用 {@code db:} 或 {@code classpath:} 前缀。
     */
    private static boolean isDraftDefinition(ScriptDefinition definition) {
        return definition != null && definition.location() != null
                && definition.location().startsWith("test:");
    }

    @PreDestroy
    public void shutdown() {
        sandboxExecutor.shutdownNow();
        // 与懒初始化共用同一把锁：避免关闭时后台预热正好在构建引擎
        synchronized (this) {
            if (sharedEngine != null) {
                sharedEngine.close();
                sharedEngine = null;
            }
        }
    }
}
