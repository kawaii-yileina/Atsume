package com.elaina.search.script.doctor.review;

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
}
