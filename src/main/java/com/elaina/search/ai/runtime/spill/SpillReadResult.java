package com.elaina.search.ai.runtime.spill;

/**
 * 分页回读结果。
 *
 * @param content    本次返回的片段
 * @param totalChars 文件总字符数
 * @param nextOffset 下一次读取的偏移；已到末尾时为 -1
 * @author elaina
 */
public record SpillReadResult(String content, int totalChars, int nextOffset) {
}
