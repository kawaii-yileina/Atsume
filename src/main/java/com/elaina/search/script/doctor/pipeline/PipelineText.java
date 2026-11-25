package com.elaina.search.script.doctor.pipeline;

import java.util.List;

import cn.hutool.core.util.StrUtil;

/**
 * 工作流步骤共用的文案处理。
 *
 * @author elaina
 */
public final class PipelineText {

    private PipelineText() {
    }

    /**
     * 取多行原因的第一行，作为时间线上的一句话结果。
     */
    public static String firstLine(List<String> reasons) {
        if (reasons == null || reasons.isEmpty()) {
            return "未提供具体原因";
        }
        String first = StrUtil.blankToDefault(reasons.get(0), "未提供具体原因");
        return StrUtil.maxLength(first, 200);
    }
}
