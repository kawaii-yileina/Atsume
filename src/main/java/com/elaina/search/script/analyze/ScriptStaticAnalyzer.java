package com.elaina.search.script.analyze;

/**
 * 脚本静态分析 SPI（A4.1 §9.1）：对未执行的脚本做静态安全扫描
 * 新增分析方式 = 新增实现类。
 *
 * @author elaina
 */
public interface ScriptStaticAnalyzer {

    /**
     * 扫描脚本原文
     *
     * @param content 脚本全文
     * @return 扫描结果（通过 / 违规项）
     */
    StaticAnalysisResult analyze(String content);
}
