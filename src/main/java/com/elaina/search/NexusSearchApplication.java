package com.elaina.search;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * NexusSearch 启动类。AI 助手、脚本工坊与模型调用全部在本地 Java 内完成，不再依赖 Python 服务。
 *
 * @author elaina
 */
@SpringBootApplication
@MapperScan("com.elaina.search.mapper")
@EnableScheduling
@ConfigurationPropertiesScan
public class NexusSearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(NexusSearchApplication.class, args);
    }
}
