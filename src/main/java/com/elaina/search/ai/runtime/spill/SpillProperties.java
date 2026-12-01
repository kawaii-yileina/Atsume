package com.elaina.search.ai.runtime.spill;

import java.nio.file.Path;
import java.nio.file.Paths;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Data;

/**
 * 工具结果落盘配置（atsume.ai.spill.*）。
 *
 * 目录为空时跟随 ATSUME_DATA_DIR，绝不回退到系统临时目录，
 * 避免桌面版把大文本写到 C 盘。
 *
 * @author elaina
 */
@Data
@ConfigurationProperties(prefix = "atsume.ai.spill")
public class SpillProperties {

    /**
     * 落盘根目录；为空时使用 {ATSUME_DATA_DIR}/tmp/agent-spill。
     */
    private String dir = "";

    /**
     * 单次回读的最大字符数，防止模型用 readSpill 一次把完整大文件重新灌回上下文。
     */
    private int maxReadChars = 4_000;

    /**
     * 落盘文件保留天数；启动时清理超过该天数的旧任务目录。小于等于 0 表示不清理。
     */
    private int retentionDays = 3;

    /**
     * 解析落盘根目录。
     */
    public Path resolveRoot() {
        if (dir != null && !dir.isBlank()) {
            return Paths.get(dir.trim()).toAbsolutePath().normalize();
        }
        String dataDir = System.getenv("ATSUME_DATA_DIR");
        if (dataDir == null || dataDir.isBlank()) {
            dataDir = "./data";
        }
        return Paths.get(dataDir, "tmp", "agent-spill").toAbsolutePath().normalize();
    }
}
