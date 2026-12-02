package com.elaina.search.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.elaina.search.model.WorkItem;
import com.elaina.search.model.WorkSource;
import com.elaina.search.model.context.SearchContext;
import com.elaina.search.model.vo.work.WorkDetailVO;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 作品域缓存门面：未命中回源、命中后不再回源、空结果不固化。
 *
 * @author elaina
 */
class WorkDetailCacheTest {

    private final WorkDetailCache cache = new WorkDetailCache(new AtsumeCacheManager());

    @Test
    @DisplayName("详情未命中时回源一次，命中后不再回源")
    void should_load_detail_once() {
        WorkDetailVO detail = WorkDetailVO.builder()
                .summary(WorkItem.builder().title("示例作品").contentType("anime").build())
                .units(List.of())
                .resources(List.of())
                .build();
        AtomicInteger loads = new AtomicInteger();

        WorkDetailVO first = cache.getOrLoadDetail("https://example.com/1", SearchContext.empty(),
                () -> {
                    loads.incrementAndGet();
                    return detail;
                });
        WorkDetailVO second = cache.getOrLoadDetail("https://example.com/1", SearchContext.empty(),
                () -> {
                    loads.incrementAndGet();
                    return null;
                });

        assertEquals(1, loads.get());
        assertEquals("示例作品", first.getSummary().getTitle());
        assertEquals("示例作品", second.getSummary().getTitle());
    }

    @Test
    @DisplayName("同一详情并发未命中时只回源一次")
    void should_load_detail_once_concurrently() throws Exception {
        WorkDetailVO detail = WorkDetailVO.builder()
                .summary(WorkItem.builder().title("示例作品").contentType("anime").build())
                .units(List.of())
                .resources(List.of())
                .build();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch loadStarted = new CountDownLatch(1);
        CountDownLatch releaseLoad = new CountDownLatch(1);
        AtomicInteger loads = new AtomicInteger();
        try {
            Future<WorkDetailVO> first = pool.submit(() -> cache.getOrLoadDetail(
                    "https://example.com/concurrent", SearchContext.empty(), () -> {
                        loads.incrementAndGet();
                        loadStarted.countDown();
                        awaitQuietly(releaseLoad);
                        return detail;
                    }));
            assertTrue(loadStarted.await(2, TimeUnit.SECONDS), "回源没有开始");
            Future<WorkDetailVO> second = pool.submit(() -> cache.getOrLoadDetail(
                    "https://example.com/concurrent", SearchContext.empty(), () -> {
                        loads.incrementAndGet();
                        return detail;
                    }));
            // 给第二个线程进入等待同一缓存键的机会，再放行第一个回源
            Thread.sleep(100);
            releaseLoad.countDown();

            assertEquals("示例作品", first.get(2, TimeUnit.SECONDS).getSummary().getTitle());
            assertEquals("示例作品", second.get(2, TimeUnit.SECONDS).getSummary().getTitle());
            assertEquals(1, loads.get());
        } finally {
            pool.shutdownNow();
        }
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待并发回源被中断", e);
        }
    }

    @Test
    @DisplayName("回源返回 null 时不写入缓存，下次仍会回源")
    void should_not_cache_null_detail() {
        AtomicInteger loads = new AtomicInteger();

        assertNull(cache.getOrLoadDetail("https://example.com/2", SearchContext.empty(), () -> {
            loads.incrementAndGet();
            return null;
        }));
        assertNull(cache.getOrLoadDetail("https://example.com/2", SearchContext.empty(), () -> {
            loads.incrementAndGet();
            return null;
        }));

        assertEquals(2, loads.get());
    }

    @Test
    @DisplayName("来源聚合结果按作品维度缓存")
    void should_load_source_group_once() {
        WorkItem item = WorkItem.builder()
                .contentType("anime")
                .title("示例作品")
                .sources(List.of(WorkSource.builder()
                        .sourceName("示例源")
                        .detailUrl("https://example.com/1")
                        .build()))
                .build();
        AtomicInteger loads = new AtomicInteger();

        WorkItem first = cache.getOrLoadSourceGroup("anime", "示例作品", SearchContext.empty(),
                () -> {
                    loads.incrementAndGet();
                    return item;
                });
        WorkItem second = cache.getOrLoadSourceGroup("anime", "示例作品", SearchContext.empty(),
                () -> {
                    loads.incrementAndGet();
                    return null;
                });

        assertEquals(1, loads.get());
        assertEquals(1, first.getSources().size());
        assertEquals("示例源", second.getSources().get(0).getSourceName());
    }
}
