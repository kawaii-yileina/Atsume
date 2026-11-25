package com.elaina.search.config.persistence;

import java.util.Locale;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置：分页插件
 *
 * @author elaina
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 分页方言由运行配置决定：服务端默认 MySQL，桌面版显式切到 SQLite。
     */
    private final DbType dbType;

    public MybatisPlusConfig(@Value("${nexus.persistence.db-type:MYSQL}") String dbType) {
        this.dbType = DbType.valueOf(dbType.trim().toUpperCase(Locale.ROOT));
    }

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        PaginationInnerInterceptor paginationInnerInterceptor = new PaginationInnerInterceptor(dbType);
        // 单页超过上限时强制收缩，防止恶意大分页拖垮数据库
        paginationInnerInterceptor.setMaxLimit(100L);
        interceptor.addInnerInterceptor(paginationInnerInterceptor);
        return interceptor;
    }
}
