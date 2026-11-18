package com.elaina.search.script;
import com.elaina.search.script.model.ScriptMeta;
import com.elaina.search.script.test.ScriptTestValidator;
import com.elaina.search.script.test.TestExecution;
import com.elaina.search.script.test.TestReport;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 沙箱测试校验器测试（A4.1 §9.5）：结构/必填/主机/双关键词反硬编码
 *
 * @author elaina
 */
class ScriptTestValidatorTest {

    private final ScriptTestValidator validator = new ScriptTestValidator();

    private ScriptMeta meta(String... hosts) {
        ScriptMeta meta = new ScriptMeta();
        meta.setName("demo");
        meta.setSearchType("illustration");
        meta.setAllowedHosts(List.of(hosts));
        return meta;
    }

    private TestExecution execution(Map<String, Object> item) {
        return new TestExecution(true, Map.of("items", List.of(item)), null, 10L);
    }

    private Map<String, Object> item(String title, String url) {
        return Map.of("title", title, "url", url);
    }

    @Test
    @DisplayName("合法结果：结构完整、主机白名单、双关键词不同 → 通过")
    void should_pass_valid_results() {
        TestReport report = validator.validate(meta("example.com"),
                execution(item("a", "https://example.com/a")),
                execution(item("b", "https://example.com/b")));
        assertTrue(report.passed(), report.messages().toString());
    }

    @Test
    @DisplayName("双关键词结果完全相同 → 判定硬编码假数据")
    void should_reject_identical_results() {
        TestReport report = validator.validate(meta("example.com"),
                execution(item("same", "https://example.com/same")),
                execution(item("same", "https://example.com/same")));
        assertFalse(report.passed());
    }

    @Test
    @DisplayName("URL 主机不在 allowedHosts → 不通过")
    void should_reject_host_outside_allowlist() {
        TestReport report = validator.validate(meta("example.com"),
                execution(item("a", "https://evil.com/a")),
                execution(item("b", "https://example.com/b")));
        assertFalse(report.passed());
    }

    @Test
    @DisplayName("缺少 items 数组 → 不通过")
    void should_reject_bad_structure() {
        TestExecution bad = new TestExecution(true, Map.of("data", List.of()), null, 1L);
        TestReport report = validator.validate(meta("example.com"),
                bad, execution(item("b", "https://example.com/b")));
        assertFalse(report.passed());
    }

    @Test
    @DisplayName("执行失败 → 不通过")
    void should_reject_failed_execution() {
        TestReport report = validator.validate(meta("example.com"),
                TestExecution.failed("boom"), execution(item("b", "https://example.com/b")));
        assertFalse(report.passed());
    }
}
