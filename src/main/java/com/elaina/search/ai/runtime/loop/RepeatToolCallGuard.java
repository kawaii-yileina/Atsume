package com.elaina.search.ai.runtime.loop;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 重复工具调用提醒。
 *
 * 只提醒、不拦截：同一工具相同参数累计出现 3、5、8 次时追加提示，
 * 让模型知道自己在原地打转，同时不误伤合法的重复读取。
 *
 * @author elaina
 */
public final class RepeatToolCallGuard {

    private static final int[] REMIND_AT = {3, 5, 8};

    private final Map<String, Integer> counts = new HashMap<>();

    /**
     * 记录一次调用；达到提醒阈值时返回提示文本。
     */
    public Optional<String> observe(String toolName, String arguments) {
        String key = toolName + "|" + (arguments == null ? "" : arguments);
        int count = counts.merge(key, 1, Integer::sum);
        for (int threshold : REMIND_AT) {
            if (count == threshold) {
                return Optional.of("提醒：同一工具相同参数已调用 " + count
                        + " 次仍未取得新进展。请检查上一次结果，换一种方式或直接给出结论。");
            }
        }
        return Optional.empty();
    }
}
