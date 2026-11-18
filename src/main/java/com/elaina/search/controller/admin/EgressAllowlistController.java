package com.elaina.search.controller.admin;

import java.util.List;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.service.egress.EgressAllowlistService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理员实时维护出网白名单。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/admin/egress")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class EgressAllowlistController {

    private final EgressAllowlistService allowlistService;

    @GetMapping
    public BaseResponse<List<String>> list() {
        return ResultUtils.success(allowlistService.list());
    }

    @PutMapping
    public BaseResponse<List<String>> update(@RequestBody List<String> hosts) {
        return ResultUtils.success(allowlistService.update(hosts));
    }
}
