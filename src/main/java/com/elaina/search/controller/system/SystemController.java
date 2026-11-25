package com.elaina.search.controller.system;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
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

    private final JdbcTemplate jdbcTemplate;

    /**
     * 就绪检查：数据库可查询时返回 true。
     */
    @GetMapping("/ready")
    public BaseResponse<Boolean> ready() {
        Integer value = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
        return ResultUtils.success(value != null && value == 1);
    }
}
