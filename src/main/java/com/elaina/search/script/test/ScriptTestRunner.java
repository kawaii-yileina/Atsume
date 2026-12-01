package com.elaina.search.script.test;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.engine.ScriptHttpEvidence;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;

import java.util.List;
import java.util.Map;

import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.model.ScriptMetaParser;
import com.elaina.search.utils.http.HostCircuitBreaker;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 沙箱测试执行器（A4.1 §9.5 TEST 阶段）：把候选脚本在沙箱里真跑一次
 * 只负责"跑"，结果判定交给 {@link ScriptTestValidator}。
 *
 * @author elaina
 */
@Component
@Slf4j
public class ScriptTestRunner {

    private final GalleryScriptEngine engine;

    private final HostCircuitBreaker circuitBreaker;

    public ScriptTestRunner(GalleryScriptEngine engine) {
        this(engine, new HostCircuitBreaker());
    }

    @Autowired
    public ScriptTestRunner(GalleryScriptEngine engine, HostCircuitBreaker circuitBreaker) {
        this.engine = engine;
        this.circuitBreaker = circuitBreaker;
    }

    /**
     * 用指定关键词执行脚本
     */
    public TestExecution execute(String scriptName, String content, String keyword) {
        return execute(scriptName, content, keyword, 1, null);
    }

    /**
     * 用指定关键词和页码执行脚本。
     *
     * 分页自检需要真实调用 search(page)，并像线上一样通过 opts.filters.pageSize
     * 告诉脚本每页条数；传 null 时保持原有单页行为。
     */
    public TestExecution execute(String scriptName, String content, String keyword,
                                 long page, Map<String, Object> opts) {
        List<String> hosts = allowedHosts(content);
        String blockedHost = hosts.stream().filter(circuitBreaker::isHostBlocked)
                .findFirst().orElse(null);
        if (blockedHost != null) {
            return new TestExecution(false, Map.of(),
                    circuitBreaker.blockedMessage(blockedHost), 0L, new ScriptHttpEvidence());
        }
        long start = System.currentTimeMillis();
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        TestExecution execution;
        try {
            Map<String, Object> result = engine.invokeSearch(scriptName, content, keyword, page,
                    opts, evidence);
            execution = new TestExecution(true, result, null,
                    System.currentTimeMillis() - start, evidence);
        } catch (ScriptExecutionException e) {
            log.debug("script test run failed, script={}, reason={}", scriptName, e.getMessage());
            execution = new TestExecution(false, Map.of(), e.getMessage(),
                    System.currentTimeMillis() - start, evidence);
        } catch (RuntimeException e) {
            log.debug("script test run error, script={}, reason={}", scriptName, e.getMessage());
            execution = new TestExecution(false, Map.of(), "运行异常: " + e.getMessage(),
                    System.currentTimeMillis() - start, evidence);
        }
        recordCircuit(hosts, evidence);
        return execution;
    }

    /**
     * 用指定详情页/播放页执行 detail(url)。
     *
     * 脚本没有实现 detail 时返回 skipped，不当作失败；真实执行失败才返回 failed。
     */
    public ScriptDetailTestResult executeDetail(String scriptName, String content, String url) {
        List<String> hosts = allowedHosts(content);
        String blockedHost = hosts.stream().filter(circuitBreaker::isHostBlocked)
                .findFirst().orElse(null);
        if (blockedHost != null) {
            return ScriptDetailTestResult.done(new TestExecution(false, Map.of(),
                    circuitBreaker.blockedMessage(blockedHost), 0L, new ScriptHttpEvidence()));
        }
        long start = System.currentTimeMillis();
        ScriptHttpEvidence evidence = new ScriptHttpEvidence();
        try {
            Map<String, Object> result = engine.invokeDetail(scriptName, content, url, evidence);
            recordCircuit(hosts, evidence);
            return ScriptDetailTestResult.done(
                    new TestExecution(true, result, null, System.currentTimeMillis() - start,
                            evidence));
        } catch (ScriptNoDetailException e) {
            log.debug("script has no detail, script={}", scriptName);
            return ScriptDetailTestResult.noDetail();
        } catch (ScriptExecutionException e) {
            log.debug("script detail test failed, script={}, reason={}", scriptName, e.getMessage());
            recordCircuit(hosts, evidence);
            return ScriptDetailTestResult.done(new TestExecution(false, Map.of(), e.getMessage(),
                    System.currentTimeMillis() - start, evidence));
        } catch (RuntimeException e) {
            log.debug("script detail test error, script={}, reason={}", scriptName, e.getMessage());
            recordCircuit(hosts, evidence);
            return ScriptDetailTestResult.done(new TestExecution(false, Map.of(),
                    "运行异常: " + e.getMessage(), System.currentTimeMillis() - start, evidence));
        }
    }

    /**
     * 取脚本声明的全部主机；通配域名去掉前缀，用于熔断检查和记录
     */
    private List<String> allowedHosts(String content) {
        ScriptMeta meta = ScriptMetaParser.parse(content);
        if (meta == null || meta.getAllowedHosts() == null) {
            return List.of();
        }
        return meta.getAllowedHosts().stream()
                .filter(StringUtils::isNotBlank)
                .map(host -> host.startsWith("*.") ? host.substring(2) : host)
                .distinct()
                .toList();
    }

    /**
     * 把 429/503 按实际请求路径写入共享熔断器；
     * 证据里没有主机时退回脚本声明的全部主机，避免漏记。
     */
    private void recordCircuit(List<String> hosts, ScriptHttpEvidence evidence) {
        if (evidence == null) {
            return;
        }
        for (ScriptHttpEvidence.RequestStatus status : evidence.statusesByRequest()) {
            String host = StringUtils.defaultIfBlank(status.host(), "");
            if (StringUtils.isBlank(host)) {
                hosts.forEach(fallback -> circuitBreaker.recordStatus(fallback, status.status()));
                continue;
            }
            // 带路径的请求按路径段熔断；没有路径时保持主机级熔断。
            // 查询串必须带上：/?s=关键词 和首页是同一个路径，丢掉查询串会把
            // 单个搜索入口的 429 升级成整站熔断。
            String scope = StringUtils.isBlank(status.path())
                    ? host : "https://" + host + status.path();
            if (StringUtils.isNotBlank(status.query())) {
                scope = scope + "?" + status.query();
            }
            circuitBreaker.recordStatus(scope, status.status());
        }
    }
}
