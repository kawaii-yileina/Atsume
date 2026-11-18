package com.elaina.search.controller.admin;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.entity.personal.DiscoveryItem;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.service.personal.DiscoveryService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 发掘池管理接口（A3.4 审核台，admin）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/discovery/admin")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class AdminDiscoveryController {

    private final DiscoveryService discoveryService;

    /**
     * 全用户发掘内容分页（可按状态过滤：pending/liked/disliked/removed）
     */
    @GetMapping("/list")
    public BaseResponse<IPage<DiscoveryItem>> list(@RequestParam(defaultValue = "1") long current,
                                                   @RequestParam(defaultValue = "10") long pageSize,
                                                   @RequestParam(required = false) String status) {
        return ResultUtils.success(discoveryService.adminPage(current, pageSize, status));
    }

    /**
     * 下架（remove）/ 恢复（restore）：下架后所有用户 Feed 不可见
     */
    @PostMapping("/{id}/moderate")
    public BaseResponse<Boolean> moderate(@PathVariable long id,
                                          @RequestParam boolean remove) {
        return ResultUtils.success(discoveryService.moderate(id, remove));
    }
}
