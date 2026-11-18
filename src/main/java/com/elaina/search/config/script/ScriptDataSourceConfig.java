package com.elaina.search.config.script;
import com.elaina.search.config.search.SearchProperties;
import com.elaina.search.datasource.DataSourceRegistry;
import com.elaina.search.datasource.TypedDataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.elaina.search.datasource.script.ScriptDataSource;
import com.elaina.search.datasource.work.AnimeDataSource;
import com.elaina.search.datasource.work.WorkDataSource;
import com.elaina.search.model.enums.SearchTypeEnum;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.image.ImageProxy;
import com.elaina.search.service.work.AnimeMetadataService;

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

    @Bean
    public WorkDataSource novelScriptDataSource(ScriptRegistry scriptRegistry,
                                                SearchProperties searchProperties) {
        return workDataSource(SearchTypeEnum.NOVEL, scriptRegistry, searchProperties);
    }

    @Bean
    public WorkDataSource comicScriptDataSource(ScriptRegistry scriptRegistry,
                                                SearchProperties searchProperties) {
        return workDataSource(SearchTypeEnum.COMIC, scriptRegistry, searchProperties);
    }

    @Bean
    public AnimeDataSource animeDataSource(AnimeMetadataService metadataService,
                                           ScriptRegistry scriptRegistry,
                                           SearchProperties searchProperties) {
        WorkDataSource sources = workDataSource(SearchTypeEnum.ANIME, scriptRegistry,
                searchProperties);
        return new AnimeDataSource(metadataService, sources);
    }

    @Bean
    public WorkDataSource dramaScriptDataSource(ScriptRegistry scriptRegistry,
                                                SearchProperties searchProperties) {
        return workDataSource(SearchTypeEnum.DRAMA, scriptRegistry, searchProperties);
    }

    private WorkDataSource workDataSource(SearchTypeEnum type, ScriptRegistry scriptRegistry,
                                          SearchProperties searchProperties) {
        return new WorkDataSource(type.getValue(), scriptRegistry,
                searchProperties.getFailureSkipThreshold(),
                searchProperties.getFailureSkipCooldownMinutes());
    }
}
