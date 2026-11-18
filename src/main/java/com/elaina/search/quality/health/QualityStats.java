package com.elaina.search.quality.health;

/**
 * 单次搜索的质量统计（请求内顺序处理，不跨线程共享）
 *
 * @author elaina
 */
public class QualityStats {

    private int duplicateRemoved;

    private int deadLinkRemoved;

    public void incrementDuplicate() {
        this.duplicateRemoved++;
    }

    public void addDeadLink(int count) {
        this.deadLinkRemoved += Math.max(0, count);
    }

    public int getDuplicateRemoved() {
        return duplicateRemoved;
    }

    public int getDeadLinkRemoved() {
        return deadLinkRemoved;
    }
}
