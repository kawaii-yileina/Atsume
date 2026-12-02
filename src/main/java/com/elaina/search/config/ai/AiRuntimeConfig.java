package com.elaina.search.config.ai;

import com.elaina.search.ai.runtime.context.ToolResultLimits;
import com.elaina.search.ai.runtime.spill.SpillLimits;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 运行时固定限制的默认实例。
 *
 * 单独暴露为 Bean 是为了让测试可以注入自定义值，生产环境始终使用默认实例。
 *
 * @author elaina
 */
@Configuration
public class AiRuntimeConfig {

    @Bean
    public ToolResultLimits toolResultLimits() {
        return ToolResultLimits.DEFAULT;
    }

    @Bean
    public SpillLimits spillLimits() {
        return SpillLimits.DEFAULT;
    }
}
