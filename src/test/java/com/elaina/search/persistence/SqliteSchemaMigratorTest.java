package com.elaina.search.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import com.elaina.search.config.persistence.SqliteSchemaMigrator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

/**
 * SQLite 版本化迁移测试：新库一次建到最新版本，旧库能补列，重复执行保持幂等。
 *
 * @author elaina
 */
class SqliteSchemaMigratorTest {

    @Test
    @DisplayName("新库：执行到最新版本并建出全部业务表")
    void should_create_latest_schema_for_new_database(@TempDir Path tempDir) throws Exception {
        SQLiteDataSource dataSource = dataSource(tempDir.resolve("fresh.db"));
        new SqliteSchemaMigrator().migrate(dataSource);

        try (Connection connection = dataSource.getConnection()) {
            assertEquals(12, currentVersion(connection));
            assertTrue(tableExists(connection, "script_dev_task"));
            assertTrue(tableExists(connection, "script_revision_step"));
            assertTrue(tableExists(connection, "llm_call_log"));
            assertTrue(columnExists(connection, "script_dev_task", "source_script_name"));
            assertTrue(columnExists(connection, "favorite_item", "status"));
            assertTrue(tableExists(connection, "script_source_history"));
            assertTrue(tableExists(connection, "discover_cache"));
            assertTrue(tableExists(connection, "script_source_health"));
            assertFalse(tableExists(connection, "user"));
            assertFalse(columnExists(connection, "script_dev_task", "owner_user_id"));
        }
    }

    @Test
    @DisplayName("旧库：缺少 source_script_name 时自动补列，不丢原有数据")
    void should_upgrade_legacy_database_in_place(@TempDir Path tempDir) throws Exception {
        SQLiteDataSource dataSource = dataSource(tempDir.resolve("legacy.db"));
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE "script_dev_task" (
                        "id" INTEGER PRIMARY KEY AUTOINCREMENT,
                        "task_no" TEXT NOT NULL,
                        "owner_user_id" INTEGER NOT NULL,
                        "kind" TEXT NOT NULL,
                        "target_url" TEXT NULL,
                        "requirement" TEXT NULL,
                        "visibility" TEXT NOT NULL DEFAULT 'PRIVATE',
                        "status" TEXT NOT NULL DEFAULT 'QUEUED',
                        "stage" TEXT NULL,
                        "round_no" INTEGER NOT NULL DEFAULT 0,
                        "error_message" TEXT NULL,
                        "create_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
                        "update_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
                    )
                    """);
            statement.execute("""
                    INSERT INTO "script_dev_task" ("task_no", "owner_user_id", "kind", "status")
                    VALUES ('SD-LEGACY', 1, 'NEW', 'SUCCEEDED')
                    """);
        }
        assertFalse(columnExists(dataSource, "script_dev_task", "source_script_name"));

        new SqliteSchemaMigrator().migrate(dataSource);

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COUNT(*) FROM \"script_dev_task\" WHERE \"task_no\" = 'SD-LEGACY'")) {
            assertTrue(columnExists(connection, "script_dev_task", "source_script_name"));
            assertTrue(columnExists(connection, "favorite_item", "status"));
            assertTrue(columnExists(connection, "script_revision_event", "tokens_cache_read"));
            assertEquals(12, currentVersion(connection));
            assertTrue(resultSet.next());
            assertEquals(1, resultSet.getInt(1), "补列不能删除已有任务");
        }
    }

    @Test
    @DisplayName("重复执行：已应用版本不会重复运行")
    void should_be_idempotent(@TempDir Path tempDir) throws Exception {
        SQLiteDataSource dataSource = dataSource(tempDir.resolve("repeat.db"));
        SqliteSchemaMigrator migrator = new SqliteSchemaMigrator();
        migrator.migrate(dataSource);
        // 第二个实例模拟下次启动，仍然不应报错或重复记录版本
        new SqliteSchemaMigrator().migrate(dataSource);

        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM \"schema_version\"")) {
            assertTrue(resultSet.next());
            assertEquals(12, resultSet.getInt(1));
        }
    }

    private SQLiteDataSource dataSource(Path database) {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl("jdbc:sqlite:" + database.toAbsolutePath().toString().replace('\\', '/'));
        return dataSource;
    }

    private int currentVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COALESCE(MAX(\"version\"), 0) FROM \"schema_version\"")) {
            return resultSet.next() ? resultSet.getInt(1) : 0;
        }
    }

    private boolean tableExists(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = '" + table + "'")) {
            return resultSet.next() && resultSet.getInt(1) > 0;
        }
    }

    private boolean columnExists(SQLiteDataSource dataSource, String table, String column) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return columnExists(connection, table, column);
        }
    }

    private boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("PRAGMA table_info(\"" + table + "\")")) {
            List<String> columns = new ArrayList<>();
            while (resultSet.next()) {
                columns.add(resultSet.getString("name"));
            }
            return columns.contains(column);
        }
    }
}
