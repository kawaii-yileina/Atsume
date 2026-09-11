package com.elaina.search.script.quality;

import java.util.List;

/**
 * 质量评估结果（A4.1 §9.1 QualityEvaluator）
 *
 * @param passed  是否达标
 * @param score   评分（0-100）
 * @param reasons 评估说明
 * @author elaina
 */
public record QualityReport(boolean passed, int score, List<String> reasons) {
}
