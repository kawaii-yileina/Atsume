package com.elaina.search.config.security;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 本地接口安全配置。
 *
 * 桌面端的 Java 后端只监听回环地址，但回环地址本身不是身份校验：
 * 恶意网页可以通过 DNS rebinding 访问 127.0.0.1，本机其它进程也能直接调用。
 * 因此每次启动由 Flutter 启动器生成会话令牌，通过环境变量注入后端，
 * 两边都只在内存里持有，不落盘。
 *
 * @author elaina
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "atsume.local-api")
public class LocalApiProperties {

    /**
     * 本次启动的访问令牌。为空说明后端被单独启动（没有经过桌面启动器），
     * 此时接口一律拒绝，避免出现“以为有校验其实没有”的配置。
     */
    private String token = "";

    /**
     * 后端实例信息文件路径，内容包含 pid、端口和关闭密钥。
     *
     * 启动器用它清理上一次异常退出留下的 Java 进程，避免出现孤儿进程。
     */
    private String instanceFile = "./data/backend.json";
}
