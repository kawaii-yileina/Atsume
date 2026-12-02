package com.elaina.search.manager;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.elaina.search.cache.AtsumeCacheManager;
import com.elaina.search.cache.WorkDetailCache;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;
import com.elaina.search.model.WorkItem;
import com.elaina.search.model.context.SearchContext;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 来源聚合查找：负结果缓存不能改变查询语义。
 *
 * @author elaina
 */
class WorkGroupLookupImplTest {

    @Test
    @DisplayName("未匹配时首次与后续调用都返回 null，且只查一次源站")
    void should_keep_not_found_semantics_after_caching() {
        DataSourceRegistry registry = mock(DataSourceRegistry.class);
        TypedDataSource<WorkItem> dataSource = mock(TypedDataSource.class);
        when(registry.<WorkItem>getDataSourceByType("anime")).thenReturn(dataSource);
        when(dataSource.doSearch(eq("不存在的作品"), eq(1L), eq(10L),
                any(SearchContext.class))).thenReturn(new Page<WorkItem>());

        WorkGroupLookupImpl lookup = new WorkGroupLookupImpl(registry,
                new WorkDetailCache(new AtsumeCacheManager()));

        assertNull(lookup.find("不存在的作品", "anime", null, SearchContext.empty()));
        assertNull(lookup.find("不存在的作品", "anime", null, SearchContext.empty()));
        verify(dataSource, times(1)).doSearch(eq("不存在的作品"), eq(1L), eq(10L),
                any(SearchContext.class));
    }
}
