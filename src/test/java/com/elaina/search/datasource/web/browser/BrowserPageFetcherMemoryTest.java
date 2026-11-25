package com.elaina.search.datasource.web.browser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 浏览器抓取的内存门槛判定。
 *
 * 回归点：桌面版 `-Xmx160m` 时，若用 JVM 堆余量当可用内存，
 * 结果永远小于阈值，浏览器抓取会被永久跳过。
 */
class BrowserPageFetcherMemoryTest {

    @Test
    @DisplayName("容器里优先使用 cgroup 限额")
    void should_prefer_cgroup_limit() {
        assertEquals(512L, BrowserPageFetcher.chooseAvailableMemory(512L, 8192L, 64L));
    }

    @Test
    @DisplayName("没有 cgroup 时使用系统空闲内存，而不是堆余量")
    void should_use_system_free_memory_without_cgroup() {
        assertEquals(8192L, BrowserPageFetcher.chooseAvailableMemory(null, 8192L, 64L));
    }

    @Test
    @DisplayName("系统信息缺失时退回堆余量，并且不会返回负数")
    void should_fall_back_to_heap_headroom() {
        assertEquals(64L, BrowserPageFetcher.chooseAvailableMemory(null, -1L, 64L));
        assertEquals(0L, BrowserPageFetcher.chooseAvailableMemory(null, 0L, -32L));
    }
}
