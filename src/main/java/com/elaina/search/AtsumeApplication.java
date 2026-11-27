package com.elaina.search;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Atsume 启动类。AI 助手、脚本工坊与模型调用全部在本进程内完成。
 *
 * @author elaina
 */
@SpringBootApplication
@MapperScan("com.elaina.search.mapper")
@EnableScheduling
@ConfigurationPropertiesScan
public class AtsumeApplication {

    public static void main(String[] args) {
        SpringApplication.run(AtsumeApplication.class, args);
    }
}
