package com.elaina.search.ai.tools;

import java.util.Set;

/**
 * 终止型工具（P0：InkOS 的 terminal tool 思路）：这类工具一旦执行成功，其结果本身就是
 * 面向用户的最终答复，模型无需（也不应）再生成一轮文本。
 * 避免"工具已生效但用户看到空白"。
 *
 * @author elaina
 */
public final class TerminalTools {

    private static final Set<String> TERMINAL_NAMES = Set.of(
            "addToFavorites",
            "addMySubscription",
            "removeMySubscription",
            "clearMyTasteProfile",
            "developOrFixSource");

    private TerminalTools() {
    }

    public static boolean isTerminal(String toolName) {
        return toolName != null && TERMINAL_NAMES.contains(toolName);
    }
}
