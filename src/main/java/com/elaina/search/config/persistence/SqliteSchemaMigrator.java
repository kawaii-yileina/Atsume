package com.elaina.search.config.persistence;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * SQLite 结构迁移器：按版本顺序执行 classpath 下的迁移脚本，并把已执行版本记录在 schema_version 表。
 *
 * 为什么不直接用 spring.sql.init：它只会无条件执行固定脚本，既有库无法补列，也无法知道哪些脚本已经跑过。
 * 桌面版会随版本升级新增字段，必须有可重复、可追溯的结构升级路径。
 *
 * 为什么用 BeanPostProcessor：项目里存在 @PostConstruct 阶段就读取数据库的 Bean（脚本注册表、
 * 出网白名单等），普通 Bean 的创建顺序无法保证迁移一定先于它们。DataSource 刚创建完就执行迁移，
 * 是所有数据库访问之前最确定的时机。
 *
 * @author elaina
 */
@Slf4j
@Component
public class SqliteSchemaMigrator implements BeanPostProcessor {

    /**
     * 迁移脚本命名约定：V{版本}__{说明}.sql，版本必须是正整数且不能重复。
     */
    private static final Pattern MIGRATION_NAME = Pattern.compile("^V(\\d+)__.+\\.sql$");

    private static final String MIGRATION_LOCATION = "classpath:db/sqlite/migrations/V*.sql";

    private final AtomicBoolean migrated = new AtomicBoolean(false);

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof DataSource dataSource && migrated.compareAndSet(false, true)) {
            migrate(dataSource);
        }
        return bean;
    }

    /**
     * 执行所有未应用的迁移；非 SQLite 数据源直接跳过，便于以后恢复其他数据库。
     */
    public void migrate(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            if (!isSqlite(connection)) {
                return;
            }
            ensureVersionTable(connection);
            int currentVersion = currentVersion(connection);
            List<Migration> migrations = loadMigrations();
            int applied = 0;
            for (Migration migration : migrations) {
                if (migration.version() <= currentVersion) {
                    continue;
                }
                apply(connection, migration);
                currentVersion = migration.version();
                applied++;
            }
            if (applied > 0) {
                log.info("SQLite 结构迁移完成，当前版本={}，本次执行={} 个脚本", currentVersion, applied);
            } else {
                log.debug("SQLite 结构无需迁移，当前版本={}", currentVersion);
            }
        } catch (SQLException | IOException e) {
            // 结构升级失败必须中断启动：带着缺失字段继续运行只会产生更难排查的运行时错误。
            throw new IllegalStateException("SQLite 结构迁移失败：" + e.getMessage(), e);
        }
    }

    private boolean isSqlite(Connection connection) throws SQLException {
        String product = connection.getMetaData().getDatabaseProductName();
        return product != null && product.toLowerCase(Locale.ROOT).contains("sqlite");
    }

    private void ensureVersionTable(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS "schema_version" (
                        "version" INTEGER PRIMARY KEY,
                        "description" TEXT NULL,
                        "applied_time" TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
                    )
                    """);
        }
    }

    private int currentVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COALESCE(MAX(\"version\"), 0) FROM \"schema_version\"")) {
            return resultSet.next() ? resultSet.getInt(1) : 0;
        }
    }

    /**
     * 扫描并排序迁移脚本；版本重复直接报错，避免同一版本出现两份不同实现。
     */
    private List<Migration> loadMigrations() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources(MIGRATION_LOCATION);
        List<Migration> migrations = new ArrayList<>(resources.length);
        for (Resource resource : resources) {
            String filename = resource.getFilename();
            Matcher matcher = filename == null ? null : MIGRATION_NAME.matcher(filename);
            if (matcher == null || !matcher.matches()) {
                continue;
            }
            migrations.add(new Migration(Integer.parseInt(matcher.group(1)), filename, resource));
        }
        migrations.sort(Comparator.comparingInt(Migration::version));
        for (int i = 1; i < migrations.size(); i++) {
            if (migrations.get(i).version() == migrations.get(i - 1).version()) {
                throw new IllegalStateException("迁移脚本版本重复: " + migrations.get(i).filename());
            }
        }
        return migrations;
    }

    /**
     * 单个脚本与其版本记录在同一个事务内提交，失败时整体回滚，避免出现“改了一半”的库。
     */
    private void apply(Connection connection, Migration migration) throws SQLException {
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            ScriptUtils.executeSqlScript(connection,
                    new EncodedResource(migration.resource(), StandardCharsets.UTF_8));
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO \"schema_version\" (\"version\", \"description\") VALUES (?, ?)")) {
                statement.setInt(1, migration.version());
                statement.setString(2, migration.filename());
                statement.executeUpdate();
            }
            connection.commit();
            log.info("已应用 SQLite 迁移脚本: {}", migration.filename());
        } catch (RuntimeException | SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(autoCommit);
        }
    }

    /**
     * 迁移脚本及其版本号。
     */
    private record Migration(int version, String filename, Resource resource) {
    }
}
