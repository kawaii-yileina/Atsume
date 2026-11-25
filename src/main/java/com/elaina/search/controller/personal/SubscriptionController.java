package com.elaina.search.controller.personal;

import java.util.List;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.dto.subscription.SubscriptionAddRequest;
import com.elaina.search.model.vo.personal.SubscriptionVO;
import com.elaina.search.service.personal.SubscriptionService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订阅更新流接口（创新特性②）。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/subscription")
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    /**
     * 新增订阅（幂等）。
     */
    @PostMapping("/add")
    public BaseResponse<Long> addSubscription(@RequestBody @Valid SubscriptionAddRequest addRequest) {
        return ResultUtils.success(subscriptionService.addSubscription(addRequest));
    }

    /**
     * 订阅列表。
     */
    @GetMapping("/my/list")
    public BaseResponse<List<SubscriptionVO>> listMine() {
        return ResultUtils.success(subscriptionService.listMine());
    }

    /**
     * 未读订阅数（导航红点）。
     */
    @GetMapping("/unread-count")
    public BaseResponse<Long> unreadCount() {
        return ResultUtils.success(subscriptionService.unreadCount());
    }

    /**
     * 标记已读（红点清零）。
     */
    @PostMapping("/{id}/read")
    public BaseResponse<Boolean> markRead(@PathVariable long id) {
        return ResultUtils.success(subscriptionService.markRead(id));
    }

    /**
     * 立即检查一次。
     */
    @PostMapping("/{id}/check")
    public BaseResponse<SubscriptionVO> checkNow(@PathVariable long id) {
        return ResultUtils.success(subscriptionService.checkNow(id));
    }

    /**
     * 删除订阅。
     */
    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> removeSubscription(@PathVariable long id) {
        return ResultUtils.success(subscriptionService.removeSubscription(id));
    }
}
