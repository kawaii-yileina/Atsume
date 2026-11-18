package com.elaina.search.script.test;
import com.elaina.search.script.engine.GalleryScriptEngine;
import com.elaina.search.script.error.ScriptExecutionException;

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
        long start = System.currentTimeMillis();
        try {
            Map<String, Object> result = engine.invokeSearch(scriptName, content, keyword, 1, null);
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
}
