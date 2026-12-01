package com.elaina.search.ai.runtime.edit;

/**
 * 模型提交的一段内联编辑：把脚本中出现的原文片段替换为新代码。
 *
 * 用原文而不是行号定位，是因为行号由模型自己数，错位概率高；
 * 原文锚点只要与脚本一致就能确定唯一位置。
 *
 * @param search  脚本中要被替换的原文，必须与脚本逐字一致
 * @param replace 替换后的新代码
 * @author elaina
 */
public record EditBlock(String search, String replace) {
}
