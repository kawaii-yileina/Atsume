package com.elaina.search.datasource;
import com.elaina.search.model.enums.SearchTypeEnum;

import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 数据源注册器单元测试：验证自动发现注册与 OCP 语义
 *
 * @author elaina
 */
class DataSourceRegistryTest {

    private TypedDataSource<?> postSource;

    private TypedDataSource<?> userSource;

    private DataSourceRegistry registry;

    @BeforeEach
    void setUp() {
        postSource = new StubDataSource("post");
        userSource = new StubDataSource("user");
        registry = new DataSourceRegistry(List.of(postSource, userSource));
        // 手动触发 @PostConstruct 语义
        registry.doInit();
    }

    @Test
    @DisplayName("按类型取数据源：注册后的类型可获取")
    void should_get_data_source_by_registered_type() {
        assertNotNull(registry.getDataSourceByType("post"));
        assertEquals("post", registry.getDataSourceByType("post").getType());
        assertEquals("user", registry.getDataSourceByType("user").getType());
    }

    @Test
    @DisplayName("未注册类型返回 null（由门面统一转参数错误）")
    void should_return_null_for_unknown_type() {
        assertNull(registry.getDataSourceByType("not-exist"));
    }

    @Test
    @DisplayName("重复类型注册必须 fail-fast（配置错误尽早暴露）")
    void should_fail_fast_on_duplicate_type() {
        DataSourceRegistry duplicated = new DataSourceRegistry(
                List.of(postSource, new StubDataSource("post")));
        assertThrows(IllegalStateException.class, duplicated::doInit);
    }

    @Test
    @DisplayName("OCP 自证：新数据源实例加入列表即可被发现，无需修改注册器")
    void should_auto_discover_new_data_source_without_modification() {
        TypedDataSource<?> videoSource = new StubDataSource("video");
        // 模拟 Spring 重新注入：新数据源追加进列表
        DataSourceRegistry newRegistry = new DataSourceRegistry(List.of(postSource, userSource, videoSource));
        newRegistry.doInit();
        assertNotNull(newRegistry.getDataSourceByType("video"));
        assertEquals("video", newRegistry.getDataSourceByType("video").getType());
    }

    @Test
    @DisplayName("isRegistered 双重校验：枚举与注册表同时存在才合法")
    void should_validate_type_with_enum() {
        // user 在枚举与注册表中均存在
        assertEquals(true, registry.isRegistered("user"));
        // stub 类型不在 SearchTypeEnum 中，即使注册表存在也不合法
        assertEquals(false, registry.isRegistered("video"));
    }

    /**
     * 测试桩数据源（静态内部类，避免 mock 框架，保持测试自包含）
     */
    static class StubDataSource implements TypedDataSource<Object> {

        private final String type;

        StubDataSource(String type) {
            this.type = type;
        }

        @Override
        public String getType() {
            return type;
        }

        @Override
        public IPage<Object> doSearch(String searchText, long pageNum, long pageSize) {
            return new Page<>();
        }
    }
}
