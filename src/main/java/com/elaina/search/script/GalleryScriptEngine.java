package com.elaina.search.script;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import com.elaina.search.config.ScriptProperties;
import com.elaina.search.utils.JsonUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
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
     * 共享 Engine：JS 优化编译结果跨 Context 复用，显著降低重复执行成本
     */
    private final Engine sharedEngine = Engine.newBuilder()
            .option("engine.WarnInterpreterOnly", "false")
            .build();

    /**
     * 沙箱执行专用线程池（与业务线程隔离；单线程内串行执行可安全 interrupt）
     */
    private final ExecutorService sandboxExecutor = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "script-sandbox");
        thread.setDaemon(true);
        return thread;
    });

    private final ScriptProperties properties;

    /**
     * 出网护栏（限速 + 缓存）：引擎级共享，对同一主机的所有脚本执行统一限速
     */
    private final ScriptEgressGuard egressGuard;

    /**
     * 共享 HTTP 客户端：HttpClient 每次构建都会启动 selector 线程且 Java 17 不可关闭，
     * 必须全局复用；per-execution 的请求计数/限速仍在 {@link ScriptHttpClient} 实例内维护
     */
    private final HttpClient httpClient;

    public GalleryScriptEngine(ScriptProperties properties) {
        this.properties = properties;
        this.egressGuard = new ScriptEgressGuard(properties);
        HttpClient.Builder builder = HttpClient.newBuilder()
                // 重定向必须回白名单复核，因此一律不自动跟随
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(properties.getHttpTimeoutMillis()));
        // 可选出站代理：被墙源（danbooru/pixiv/telegraph）经由代理访问
        if (properties.getProxyHost() != null && !properties.getProxyHost().isBlank()
                && properties.getProxyPort() > 0) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(
                    properties.getProxyHost(), properties.getProxyPort())));
            log.info("script http outbound proxy enabled: {}:{}", properties.getProxyHost(),
                    properties.getProxyPort());
        }
        this.httpClient = builder.build();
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
    @SuppressWarnings("unchecked")
    public Map<String, Object> invokeSearch(ScriptDefinition definition, String keyword, long page,
                                            Map<String, Object> opts) {
        Object result = runInSandbox(definition, context -> {
            Value bindings = context.getBindings("js");
            Value searchFn = bindings.getMember("search");
            if (searchFn == null || !searchFn.canExecute()) {
                throw new ScriptExecutionException("脚本缺少可执行的 search(keyword, page, opts) 函数");
            }
            // 以 JSON 为桥接：Map → JSON → 原生 JS 对象，
            // 避免 Map 宿主对象属性访问语义差异（opts.tag 在 Map 上取不到）
            Value optsValue = toJsValue(context, opts);
            return JsValues.toJava(searchFn.execute(keyword, page, optsValue));
        });
        if (!(result instanceof Map)) {
            throw new ScriptExecutionException("脚本 search 必须返回对象（含 items 数组）");
        }
        return (Map<String, Object>) result;
    }

    /**
     * 执行脚本可选的 detail(url) 函数（图集详情：由脚本自行解析站点内页结构）
     * <p>脚本未实现时抛 {@link ScriptNoDetailException}，调用方据此回退通用解析。</p>
     *
     * @param definition 脚本定义（编译缓存）
     * @param url        图集/专栏页地址
     * @return 脚本返回对象（约定含 items 数组，可选 title/cover）
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> invokeDetail(ScriptDefinition definition, String url) {
        Object result = runInSandbox(definition, context -> {
            Value detailFn = context.getBindings("js").getMember("detail");
            if (detailFn == null || !detailFn.canExecute()) {
                throw new ScriptNoDetailException(definition.meta().getName());
            }
            return JsValues.toJava(detailFn.execute(url));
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
        if (!properties.isEnabled()) {
            throw new ScriptExecutionException("脚本引擎已禁用");
        }
        AtomicReference<Context> contextRef = new AtomicReference<>();
        Future<Object> future = sandboxExecutor.submit(() -> {
            try (Context context = newSandboxContext(definition)) {
                contextRef.set(context);
                // 编译缓存 Source 在独立 Context 中求值（无跨请求状态）
                context.eval(definition.source());
                return task.run(context);
            }
        });
        try {
            return future.get(properties.getTimeoutMillis(), TimeUnit.MILLISECONDS);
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
                    + properties.getTimeoutMillis() + "ms）: " + definition.meta().getName(), e);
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
        Source source;
        try {
            source = Source.newBuilder("js", content, scriptName + ".js")
                    .cached(true)
                    .buildLiteral();
        } catch (RuntimeException e) {
            throw new ScriptExecutionException("脚本编译失败: " + e.getMessage(), e);
        }
        ScriptMeta meta = new ScriptMeta();
        meta.setName(scriptName);
        return invokeSearch(new ScriptDefinition(meta, source, "test:" + scriptName, content),
                keyword, page, opts);
    }

    /**
     * 构造一次性沙箱 Context（执行完毕随 try-with-resources 关闭释放），
     * 注入受限主机对象 http/console，并施加语句数资源限制
     */
    private Context newSandboxContext(ScriptDefinition definition) {
        Context.Builder builder = Context.newBuilder("js")
                .engine(sharedEngine)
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
                        .statementLimit(properties.getStatementLimit(), null)
                        .build());
        Context context = builder.build();
        Value bindings = context.getBindings("js");
        // 出网白名单 = 全局默认合并脚本自身声明的 allowedHosts（新源脚本据此访问目标站点），SSRF 仍拦截内网
        List<String> scriptAllowedHosts = definition == null || definition.meta() == null
                ? List.of() : definition.meta().getAllowedHosts();
        bindings.putMember("http", new ScriptHttpClient(properties, egressGuard, httpClient, scriptAllowedHosts));
        bindings.putMember("console", new ScriptConsole());
        return context;
    }

    @PreDestroy
    public void shutdown() {
        sandboxExecutor.shutdownNow();
        sharedEngine.close();
    }
}
