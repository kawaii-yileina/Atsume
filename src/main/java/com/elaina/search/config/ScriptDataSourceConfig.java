package com.elaina.search.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.elaina.search.datasource.ScriptDataSource;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.script.ScriptRegistry;
import com.elaina.search.script.image.ImageProxy;

/**
 * 脚本数据源装配：一个 searchType 一个 ScriptDataSource 实例，
 * 仍由 DataSourceRegistry 以 List&lt;TypedDataSource&gt; 自动发现（OCP：新增类型 = 加一个 @Bean）
 *
 * @author elaina
 */
@Configuration
public class ScriptDataSourceConfig {

    @Bean
    public ScriptDataSource illustrationScriptDataSource(ScriptRegistry scriptRegistry, ImageProxy imageProxy,
                                                         SearchProperties searchProperties) {
        return new ScriptDataSource(SearchTypeEnum.ILLUSTRATION.getValue(), scriptRegistry, imageProxy,
                searchProperties.getFailureSkipThreshold(), searchProperties.getFailureSkipCooldownMinutes());
    }

    @Bean
    public ScriptDataSource albumScriptDataSource(ScriptRegistry scriptRegistry, ImageProxy imageProxy,
                                                  SearchProperties searchProperties) {
        return new ScriptDataSource(SearchTypeEnum.ALBUM.getValue(), scriptRegistry, imageProxy,
                searchProperties.getFailureSkipThreshold(), searchProperties.getFailureSkipCooldownMinutes());
    }
}
