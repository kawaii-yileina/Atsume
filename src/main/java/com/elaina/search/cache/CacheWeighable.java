package com.elaina.search.cache;

/**
 * 按权重限制容量的缓存值需要实现的接口。
 *
 * 缓存无法通用地估算任意对象的内存占用，所以由值自己报告近似字符数，
 * 由缓存管理器统一换算成估算字节数。
 *
 * @author elaina
 */
public interface CacheWeighable {

    /**
     * 返回缓存值的近似字符数。
     */
    long cacheWeight();
}
