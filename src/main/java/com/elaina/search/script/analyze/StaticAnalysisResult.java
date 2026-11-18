package com.elaina.search.script.analyze;

import java.util.List;

/**
 * 静态扫描结果（A4.1 §9.3 L1）
 *
 * @param passed     是否通过
 * @param violations 违规项（未通过时非空）
 * @author elaina
 */
public record StaticAnalysisResult(boolean passed, List<String> violations) {

    public static StaticAnalysisResult pass() {
        return new StaticAnalysisResult(true, List.of());
    }

    public static StaticAnalysisResult fail(List<String> violations) {
        return new StaticAnalysisResult(false, List.copyOf(violations));
    }
}
