package com.elaina.search.controller.system;

import java.util.concurrent.atomic.AtomicBoolean;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本机运行状态接口。
 *
 * 桌面客户端启动时需要一个既能确认 Web 层已监听、又能确认 SQLite 迁移已完成的探针。
 * 这里执行一次最轻的数据库查询，不读取任何业务数据。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/system")
@RequiredArgsConstructor
public class SystemController {

    private static final Logger log = LoggerFactory.getLogger(SystemController.class);

    private final JdbcTemplate jdbcTemplate;

    private final ConfigurableApplicationContext applicationContext;

    /**
     * 保证并发关闭请求只生效一次。
     */
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    /**
     * 就绪检查：数据库可查询时返回 true。
     */
    @GetMapping("/ready")
    public BaseResponse<Boolean> ready() {
        Integer value = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        return ResultUtils.success(value != null && value == 1);
    }

    /**
     * 供桌面启动器清理上一次遗留的后端进程。
     *
     * 鉴权在 LocalApiGuardFilter 里用实例文件中的关闭密钥完成，这里不再重复判断。
     * 先返回成功响应，再在独立线程里关闭 Spring 上下文：走正常关闭流程能释放 SQLite 连接和
     * Hikari 连接池，比直接 System.exit 更干净。
     */
    @PostMapping("/shutdown")
    public BaseResponse<Boolean> shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) {
            return ResultUtils.success(true);
        }
        Thread closer = new Thread(this::closeApplicationContext, "atsume-local-shutdown");
        closer.setDaemon(false);
        closer.start();
        return ResultUtils.success(true);
    }

    private void closeApplicationContext() {
        // 留出时间把 HTTP 响应完整写回客户端，否则启动器会看到连接被重置。
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            int exitCode = SpringApplication.exit(applicationContext, () -> 0);
            log.info("收到启动器关闭请求，本地服务正常退出（代码 {}）", exitCode);
            System.exit(exitCode);
        } catch (RuntimeException e) {
            // 关闭流程本身出错也必须确保进程消失，不能留下孤儿进程。
            log.error("本地服务关闭失败，强制退出", e);
            System.exit(1);
        }
    }
}
