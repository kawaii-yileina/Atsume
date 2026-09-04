package com.elaina.search.datasource;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elaina.search.model.enums.SearchTypeEnum;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 数据源注册器（注册器模式）
 * <p><b>OCP 自证要求（编码要求 §1.2）：</b>通过 Spring 容器注入 {@code List<TypedDataSource>}
 * 自动发现全部数据源并注册，新增数据源时本类与门面<b>零修改</b>。</p>
 *
 * <p>禁止的写法：在 doInit 中逐个手写 map.put("post", postDataSource)——
 * 那会导致每新增数据源都要改注册器，违反开闭原则。</p>
 *
 * @author elaina
 */
@Component
@Slf4j
public class DataSourceRegistry {

    /**
     * Spring 自动收集的所有 TypedDataSource 实现（含未来新增的数据源）
     */
    private final List<TypedDataSource<?>> dataSources;

    /**
     * 类型 → 数据源映射（LinkedHashMap 保证遍历顺序稳定，便于管理端展示）
     */
    private volatile Map<String, TypedDataSource<?>> typeDataSourceMap = Collections.emptyMap();

    public DataSourceRegistry(List<TypedDataSource<?>> dataSources) {
        this.dataSources = dataSources;
    }

    /**
     * 容器启动后统一注册，重复类型直接 fail-fast（配置错误尽早暴露）
     */
    @PostConstruct
    public void doInit() {
        Map<String, TypedDataSource<?>> map = new LinkedHashMap<>();
        for (TypedDataSource<?> dataSource : dataSources) {
            String type = dataSource.getType();
            TypedDataSource<?> previous = map.putIfAbsent(type, dataSource);
            if (previous != null) {
                throw new IllegalStateException("重复的数据源类型注册: " + type);
            }
        }
        this.typeDataSourceMap = Collections.unmodifiableMap(map);
        log.info("DataSourceRegistry initialized, types={}", map.keySet());
    }

    /**
     * 按类型取数据源，未注册类型返回 null（由门面统一转参数错误）
     */
    @SuppressWarnings("unchecked")
    public <T> TypedDataSource<T> getDataSourceByType(String type) {
        return (TypedDataSource<T>) typeDataSourceMap.get(type);
    }

    /**
     * 已注册数据源类型清单（供管理端展示与健康检查）
     */
    public List<String> getRegisteredTypes() {
        return List.copyOf(typeDataSourceMap.keySet());
    }

    /**
     * 类型合法性校验：必须是 SearchTypeEnum 与注册表双重认可
     */
    public boolean isRegistered(String type) {
        return typeDataSourceMap.containsKey(type) && SearchTypeEnum.getEnumByValue(type) != null;
    }
}
