package com.elaina.search.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId;

/**
 * 桌面版 SQLite 启动验证：建表、种子数据、MyBatis 时间映射和分页方言。
 *
 * 账号体系已移除，这里额外确认 user 表与用户列不会重新出现。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("desktop")
class DesktopSqliteIntegrationTest {

    private static final Path TEST_DATA_DIR = createTestDataDir();

    @DynamicPropertySource
    static void sqliteProperties(DynamicPropertyRegistry registry) {
        String database = TEST_DATA_DIR.resolve("atsume-test.db").toString().replace('\\', '/');
        registry.add("spring.datasource.url",
                () -> "jdbc:sqlite:" + database + "?busy_timeout=5000&journal_mode=WAL&foreign_keys=on");
        registry.add("logging.file.name", () -> TEST_DATA_DIR.resolve("logs/atsume-test.log").toString());
        registry.add("atsume.crawler.browser.profile-dir",
                () -> TEST_DATA_DIR.resolve("browser-profiles").toString());
    }

    /**
     * 测试库放在 target 下，避免 Windows 上 Hikari 连接池未关闭时临时目录无法删除。
     */
    private static Path createTestDataDir() {
        Path directory = Path.of("target", "test-data", "desktop-sqlite-" + UUID.randomUUID());
        try {
            return Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException("无法创建 SQLite 测试目录", e);
        }
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.elaina.search.mapper.script.ScriptSourceMapper scriptSourceMapper;

    @Autowired
    private com.elaina.search.mapper.script.ScriptSourceHealthMapper scriptSourceHealthMapper;

    @Autowired
    private com.elaina.search.service.script.ScriptSourceService scriptSourceService;

    @Autowired
    private com.elaina.search.service.script.ScriptRevisionStepService scriptRevisionStepService;

    @Autowired
    private com.elaina.search.service.ai.LlmCallLogService llmCallLogService;

    @Test
    @DisplayName("桌面配置能建出全部业务表，且不再包含账号表")
    void should_initialize_all_tables_without_user_table() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'",
                String.class);
        assertEquals(21, tables.size(), "SQLite 表数量与预期不一致: " + tables);
        assertTrue(!tables.contains("user"), "账号表应已删除");
        assertTrue(tables.contains("script_source"));
        assertTrue(tables.contains("script_revision_step"));
        assertTrue(tables.contains("watch_progress"));
        assertTrue(tables.contains("source_credential"));
        assertTrue(tables.contains("discover_cache"));
        assertTrue(tables.contains("script_source_health"));
        assertTrue(tables.contains("llm_call_log"));
        assertTrue(tables.contains("schema_version"));

        Integer schemaVersion = jdbcTemplate.queryForObject(
                "SELECT MAX(version) FROM schema_version", Integer.class);
        assertEquals(12, schemaVersion, "全新数据库应直接迁移到最新结构版本");
    }

    @Test
    @DisplayName("通用步骤结果按修订和步骤去重，重复执行递增 attempt_no")
    void should_upsert_revision_step_result() {
        long revisionId = 900_001L;
        try {
            scriptRevisionStepService.begin(revisionId, 1, ScriptPipelineNodeId.STATIC.getName(), "静态检查");
            scriptRevisionStepService.finish(revisionId, 1, ScriptPipelineNodeId.STATIC.getName(), "静态检查",
                    "PASS", "代码检查通过", "{\"passed\":true}", 12L);
            scriptRevisionStepService.begin(revisionId, 2, ScriptPipelineNodeId.STATIC.getName(), "静态检查");
            scriptRevisionStepService.finish(revisionId, 2, ScriptPipelineNodeId.STATIC.getName(), "静态检查",
                    "PASS", "代码检查通过", "{\"passed\":true}", 15L);

            var steps = scriptRevisionStepService.listByRevision(revisionId);
            assertEquals(1, steps.size(), "同一修订同一步骤只应保留一行");
            assertEquals(2, steps.get(0).getAttemptNo());
            assertEquals("PASS", steps.get(0).getStatus());
            assertEquals(15L, steps.get(0).getDurationMs());
        } finally {
            jdbcTemplate.update("DELETE FROM script_revision_step WHERE revision_id = ?", revisionId);
        }
    }

    @Test
    @DisplayName("用户列已从业务表移除，单用户唯一键生效")
    void should_drop_user_columns() {
        List<String> favoriteColumns = jdbcTemplate.queryForList(
                "SELECT name FROM pragma_table_info('favorite_item')", String.class);
        assertTrue(!favoriteColumns.contains("user_id"));
        List<String> scriptColumns = jdbcTemplate.queryForList(
                "SELECT name FROM pragma_table_info('script_source')", String.class);
        assertTrue(!scriptColumns.contains("owner_user_id"));
        assertTrue(!scriptColumns.contains("visibility"));
    }

    @Test
    @DisplayName("来源健康时间字段能写入并读回")
    void should_round_trip_source_health_timestamps() {
        java.time.LocalDateTime time = java.time.LocalDateTime.now()
                .withNano(0).withSecond(0);
        com.elaina.search.model.entity.script.ScriptSourceHealth row =
                new com.elaina.search.model.entity.script.ScriptSourceHealth();
        row.setScriptName("health_round_trip");
        row.setSearchFailureCount(2);
        row.setDetailFailureCount(1);
        row.setPlaybackFailureCount(0);
        row.setLastSuccessTime(time);
        row.setLastSearchFailureTime(time);
        row.setLastFailureTime(time);
        row.setLastFailureStage("SEARCH");
        row.setLastFailureKind("NETWORK");
        row.setLastFailureReason("连接超时");
        row.setLastVerificationTime(time);
        row.setUpdateTime(time);
        assertEquals(1, scriptSourceHealthMapper.insert(row));

        var saved = scriptSourceHealthMapper.selectById("health_round_trip");
        assertNotNull(saved);
        assertEquals(time, saved.getLastSuccessTime());
        assertEquals(time, saved.getLastFailureTime());
        assertEquals("NETWORK", saved.getLastFailureKind());
        assertEquals(2, saved.getSearchFailureCount());
        scriptSourceHealthMapper.deleteById("health_round_trip");
    }

    @Test
    @DisplayName("脚本源码编辑会留快照，并能回退到上一版")
    void should_snapshot_and_rollback_script_source() {
        String first = """
                /* atsume-script
                {"name":"history_demo","searchType":"picture","displayName":"历史测试源",
                 "description":"第一版","requiresAuth":false,"allowedHosts":["example.com"]}
                */
                function search(keyword, page, opts) {
                  return { items: [{ title: keyword, url: 'https://example.com/' + keyword }] };
                }
                """;
        String second = first.replace("第一版", "第二版");

        com.elaina.search.model.entity.script.ScriptSource source =
                new com.elaina.search.model.entity.script.ScriptSource();
        source.setScriptName("history_demo");
        source.setSearchType("picture");
        source.setDisplayName("历史测试源");
        source.setDescription("第一版");
        source.setContent(first);
        source.setStatus("ACTIVE");
        source.setRequiresAuth(false);
        source.setFailureCount(0);
        assertEquals(1, scriptSourceMapper.insert(source));

        assertTrue(scriptSourceService.updateContent(source.getId(), second));
        List<com.elaina.search.model.vo.script.ScriptSourceHistoryVO> history =
                scriptSourceService.listHistory(source.getId(), 20);
        assertEquals(1, history.size(), "保存前应留一份快照");
        assertEquals("手动编辑前", history.get(0).getNote());
        assertEquals("第二版",
                com.elaina.search.script.model.ScriptMetaParser
                        .parse(scriptSourceService.getById(source.getId()).getContent())
                        .getDescription());

        assertTrue(scriptSourceService.rollback(
                source.getId(), history.get(0).getId()));
        assertEquals("第一版",
                com.elaina.search.script.model.ScriptMetaParser
                        .parse(scriptSourceService.getById(source.getId()).getContent())
                        .getDescription());
        List<com.elaina.search.model.vo.script.ScriptSourceHistoryVO> afterRollback =
                scriptSourceService.listHistory(source.getId(), 20);
        assertEquals(2, afterRollback.size(), "回退前也要留快照，保证可以再退回来");
        assertEquals("回退前", afterRollback.get(0).getNote());
    }

    @Test
    @DisplayName("模型调用日志能写入、按任务查询并按时间清理")
    void should_persist_and_query_llm_call_log() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now().withNano(0);
        com.elaina.search.model.entity.ai.LlmCallLog log =
                new com.elaina.search.model.entity.ai.LlmCallLog();
        log.setScopeType(com.elaina.search.ai.trace.LlmCallScopeType.SCRIPT_TASK.getValue());
        log.setTaskId(8123L);
        log.setRevisionId(9123L);
        log.setRoundNo(2);
        log.setStepId(com.elaina.search.script.doctor.pipeline.graph.ScriptPipelineNodeId
                .GENERATE.getName());
        log.setRole("doctor");
        log.setModel("doctor-model");
        log.setStatus(com.elaina.search.model.enums.LlmCallStatusEnum.SUCCESS.getValue());
        log.setRequestJson("{\"messages\":[{\"type\":\"user\",\"text\":\"生成脚本\"}]}");
        log.setRequestChars(46);
        log.setResponseText("完成");
        log.setResponseChars(2);
        log.setResponseThinking("先看画像");
        log.setToolCallsJson("[{\"name\":\"fetchPage\"}]");
        log.setFinishReason("STOP");
        log.setTokensInput(100);
        log.setTokensOutput(20);
        log.setTokensTotal(120);
        log.setDurationMs(1200L);
        log.setRequestTime(now);
        log.setCompleteTime(now);

        llmCallLogService.save(log);

        assertNotNull(log.getId());
        var detail = llmCallLogService.detail(log.getId());
        assertEquals(8123L, detail.getTaskId());
        assertEquals(9123L, detail.getRevisionId());
        assertEquals(now, detail.getRequestTime());
        assertEquals("完成", detail.getResponseText());
        assertEquals("先看画像", detail.getResponseThinking());
        assertEquals(120, detail.getTokensTotal());

        var page = llmCallLogService.page(new com.elaina.search.model.dto.ai.LlmCallLogQuery(
                8123L, null, null, "doctor", "SUCCESS", null, null, 1, 10));
        assertEquals(1, page.getTotal());
        assertEquals(log.getId(), page.getRecords().get(0).getId());

        assertTrue(llmCallLogService.deleteBefore(now.plusMinutes(1)) >= 1,
                "超过保留期的记录应被清理");
        assertEquals(0, llmCallLogService.page(new com.elaina.search.model.dto.ai.LlmCallLogQuery(
                8123L, null, null, null, null, null, null, 1, 10)).getTotal());
    }
}
