package com.elaina.search.script.doctor.review;

import com.elaina.search.ai.runtime.usage.TaskTokenBudget;

/**
 * 脚本安全审核 SPI（A4.1 §9.1 / §9.5）：独立于生成者的第二次判断
 *
 * @author elaina
 */
public interface ScriptReviewer {

    /**
     * 审核模型是否可用
     */
    boolean available();

    /**
     * 审核脚本
     */
    ReviewVerdict review(String scriptContent);

    /**
     * 审核脚本；compact 为 true 时使用更短、更严格的输出格式，用于输出不合法后的重试
     */
    default ReviewVerdict review(String scriptContent, boolean compact) {
        return review(scriptContent);
    }

    /**
     * 审核脚本并把真实用量计入任务预算。
     *
     * 默认实现不透传用量；支持计量的审核器应覆盖本方法，
     * 让审核成本和生成成本共用同一个上限。
     *
     * @param scriptContent 待审脚本
     * @param compact       是否使用紧凑输出格式
     * @param budget        任务 token 预算；为 null 表示不计量
     */
    default ReviewVerdict review(String scriptContent, boolean compact, TaskTokenBudget budget) {
        return review(scriptContent, compact);
    }
}
