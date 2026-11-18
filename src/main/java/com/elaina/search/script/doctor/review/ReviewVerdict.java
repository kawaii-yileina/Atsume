package com.elaina.search.script.doctor.review;

import java.util.List;

/**
 * 安全审核结论（A4.1 §9.5 AI_REVIEW 阶段）
 *
 * @param safe   是否安全（safe=false 时进入修订）
 * @param reasons 判定说明
 * @param model  审核模型
 * @author elaina
 */
public record ReviewVerdict(boolean safe, List<String> reasons, String model) {
}
