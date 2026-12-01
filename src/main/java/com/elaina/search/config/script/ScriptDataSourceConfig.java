package com.elaina.search.config.script;

import com.elaina.search.config.search.limits.SearchLimits;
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

    /**
     * 脚本执行期限制的默认实例；测试可构造同类型的自定义实例直接注入被测类。
     */
    @Bean
    public ScriptExecutionLimits scriptExecutionLimits() {
        return ScriptExecutionLimits.DEFAULT;
    }

    /**
     * 脚本工坊生成预算的默认实例。
     */
    @Bean
    public ScriptDevLimits scriptDevLimits() {
        return ScriptDevLimits.DEFAULT;
    }

    @Bean
    public ScriptDataSource illustrationScriptDataSource(ScriptRegistry scriptRegistry, ImageProxy imageProxy) {
        return new ScriptDataSource(SearchTypeEnum.ILLUSTRATION.getValue(), scriptRegistry, imageProxy,
                SearchLimits.FAILURE_SKIP_THRESHOLD, SearchLimits.FAILURE_SKIP_COOLDOWN_MINUTES);
    }

    @Bean
    public ScriptDataSource albumScriptDataSource(ScriptRegistry scriptRegistry, ImageProxy imageProxy) {
        return new ScriptDataSource(SearchTypeEnum.ALBUM.getValue(), scriptRegistry, imageProxy,
                SearchLimits.FAILURE_SKIP_THRESHOLD, SearchLimits.FAILURE_SKIP_COOLDOWN_MINUTES);
    }

    @Bean
    public WorkDataSource novelScriptDataSource(ScriptRegistry scriptRegistry) {
        return workDataSource(SearchTypeEnum.NOVEL, scriptRegistry);
    }

    @Bean
    public WorkDataSource comicScriptDataSource(ScriptRegistry scriptRegistry) {
        return workDataSource(SearchTypeEnum.COMIC, scriptRegistry);
    }

    @Bean
    public AnimeDataSource animeDataSource(AnimeMetadataService metadataService,
                                           ScriptRegistry scriptRegistry) {
        WorkDataSource sources = workDataSource(SearchTypeEnum.ANIME, scriptRegistry);
        return new AnimeDataSource(metadataService, sources);
    }

    @Bean
    public WorkDataSource dramaScriptDataSource(ScriptRegistry scriptRegistry) {
        return workDataSource(SearchTypeEnum.DRAMA, scriptRegistry);
    }

    private WorkDataSource workDataSource(SearchTypeEnum type, ScriptRegistry scriptRegistry) {
        return new WorkDataSource(type.getValue(), scriptRegistry,
                SearchLimits.FAILURE_SKIP_THRESHOLD,
                SearchLimits.FAILURE_SKIP_COOLDOWN_MINUTES);
    }
}
