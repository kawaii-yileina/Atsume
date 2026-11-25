package com.elaina.search.script.test;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;
import com.elaina.search.script.error.ScriptNoDetailException;

import java.util.Map;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 沙箱测试执行器（A4.1 §9.5 TEST 阶段）：把候选脚本在沙箱里真跑一次
 * 只负责"跑"，结果判定交给 {@link ScriptTestValidator}。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptTestRunner {

    private final GalleryScriptEngine engine;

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
        long start = System.currentTimeMillis();
        try {
            Map<String, Object> result = engine.invokeSearch(scriptName, content, keyword, page, opts);
            return new TestExecution(true, result, null, System.currentTimeMillis() - start);
        } catch (ScriptExecutionException e) {
            log.debug("script test run failed, script={}, reason={}", scriptName, e.getMessage());
            return new TestExecution(false, Map.of(), e.getMessage(), System.currentTimeMillis() - start);
        } catch (RuntimeException e) {
            log.debug("script test run error, script={}, reason={}", scriptName, e.getMessage());
            return new TestExecution(false, Map.of(), "运行异常: " + e.getMessage(),
                    System.currentTimeMillis() - start);
        }
    }

    /**
     * 用指定详情页/播放页执行 detail(url)。
     *
     * 脚本没有实现 detail 时返回 skipped，不当作失败；真实执行失败才返回 failed。
     */
    public ScriptDetailTestResult executeDetail(String scriptName, String content, String url) {
        long start = System.currentTimeMillis();
        try {
            Map<String, Object> result = engine.invokeDetail(scriptName, content, url);
            return ScriptDetailTestResult.done(
                    new TestExecution(true, result, null, System.currentTimeMillis() - start));
        } catch (ScriptNoDetailException e) {
            log.debug("script has no detail, script={}", scriptName);
            return ScriptDetailTestResult.noDetail();
        } catch (ScriptExecutionException e) {
            log.debug("script detail test failed, script={}, reason={}", scriptName, e.getMessage());
            return ScriptDetailTestResult.done(new TestExecution(false, Map.of(), e.getMessage(),
                    System.currentTimeMillis() - start));
        } catch (RuntimeException e) {
            log.debug("script detail test error, script={}, reason={}", scriptName, e.getMessage());
            return ScriptDetailTestResult.done(new TestExecution(false, Map.of(),
                    "运行异常: " + e.getMessage(), System.currentTimeMillis() - start));
        }
    }
}
