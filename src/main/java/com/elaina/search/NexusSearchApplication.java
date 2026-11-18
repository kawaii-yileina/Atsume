package com.elaina.search;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * NexusSearch 单体启动类。AI 能力由 ai-py 提供，Java 侧只保留 HTTP 代理和内部工具入口。
 *
 * @author elaina
 */
@SpringBootApplication
@MapperScan("com.elaina.search.mapper")
@EnableScheduling
@ConfigurationPropertiesScan
@ComponentScan(
        basePackages = "com.elaina.search",
        excludeFilters = @ComponentScan.Filter(
                type = FilterType.REGEX,
                pattern = {
                        "com\\.elaina\\.search\\.ai\\.(agent|tools|llm|memory|subagent).*",
                        "com\\.elaina\\.search\\.ai\\.LlmConfig",
                        "com\\.elaina\\.search\\.script\\.doctor\\..*",
                        "com\\.elaina\\.search\\.service\\.impl\\.script\\.(ScriptDevAppServiceImpl|ScriptAdminServiceImpl)"
                }))
public class NexusSearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(NexusSearchApplication.class, args);
    }
}
