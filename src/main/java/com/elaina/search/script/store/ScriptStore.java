package com.elaina.search.script.store;

import java.util.List;

/**
 * 脚本存储 SPI（A4.1 §9.1）：注册表通过它装载脚本
 * <p>新增存储方式 = 新增实现类并注册为 Bean，零改注册表。</p>
 *
 * @author elaina
 */
public interface ScriptStore {

    /**
     * 存储来源标识（classpath/file/db）
     */
    String origin();

    /**
     * 加载全部脚本原文（不含编译；编译由注册表统一完成）
     */
    List<StoredScript> loadAll();
}
