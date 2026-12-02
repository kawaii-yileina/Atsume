package com.elaina.search.ai.runtime.spill;

/**
 * 工具结果落盘存储。
 *
 * @author elaina
 */
public interface SpillStore {

    /**
     * 保存完整文本并返回可回读的绝对路径；保存失败返回 null，由调用方决定是否降级。
     *
     * @param scope    隔离范围（通常为任务 id），避免不同任务互相覆盖
     * @param toolName 工具名，用于生成可读文件名
     * @param content  完整内容
     */
    String store(String scope, String toolName, String content);

    /**
     * 分页读取落盘文件。
     *
     * @param path   绝对路径，必须位于落盘根目录内
     * @param offset 起始字符偏移
     * @param limit  本次读取字符数
     */
    SpillReadResult read(String path, int offset, int limit);

    /**
     * 删除某个隔离范围的落盘文件；任务重新开始时调用，避免旧文件被误读或无限堆积。
     */
    void clearScope(String scope);
}
