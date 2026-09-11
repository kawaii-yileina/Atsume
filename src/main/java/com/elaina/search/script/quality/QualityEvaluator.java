package com.elaina.search.script.quality;

import java.util.Map;

import com.elaina.search.script.ScriptMeta;

/**
 * 质量评估 SPI（A4.1 §9.1）：判定脚本产出内容是否满足用户要求
 * <p>内置确定性规则实现 {@link RuleQualityEvaluator}；可扩展 LLM/视觉实现。</p>
 *
 * @author elaina
 */
public interface QualityEvaluator {

    /**
     * 评估脚本一次产出的质量
     *
     * @param meta   脚本元数据（含用户需求相关声明）
     * @param result 脚本返回对象（含 items 数组）
     */
    QualityReport evaluate(ScriptMeta meta, Map<String, Object> result);
}
