package com.elaina.search.controller.personal;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.model.vo.user.LoginUserVO;
import com.elaina.search.model.vo.personal.TasteProfileVO;
import com.elaina.search.service.personal.TasteProfileService;
import com.elaina.search.service.user.UserService;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 口味画像接口（隐私红线：显式可查看、可一键清除）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/taste")
@RequiredArgsConstructor
public class TasteController {

    private final TasteProfileService tasteProfileService;

    private final UserService userService;

    /**
     * 我的画像（标签 + 关键词，按权重降序）
     */
    @GetMapping("/me")
    public BaseResponse<TasteProfileVO> getMyProfile(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(tasteProfileService.getMyProfile(loginUser.getId()));
    }

    /**
     * 一键清除画像（隐私红线；清除后随行为重新沉淀）
     */
    @DeleteMapping("/me")
    public BaseResponse<Boolean> clearMyProfile(HttpServletRequest request) {
        LoginUserVO loginUser = userService.getLoginUserMustLogin(request);
        return ResultUtils.success(tasteProfileService.clearMyProfile(loginUser.getId()));
    }
}
