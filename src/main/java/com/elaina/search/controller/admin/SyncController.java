package com.elaina.search.controller.admin;

import java.util.LinkedHashMap;
import java.util.Map;

import com.elaina.search.annotation.AuthCheck;
import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.config.app.SyncProperties;
import com.elaina.search.job.once.FullSyncPostToEs;
import com.elaina.search.manager.SensitiveWordManager;
import com.elaina.search.model.enums.UserRoleEnum;
import com.elaina.search.service.content.PostEsService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 同步与运维接口（管理员）
 *
 * @author elaina
 */
@RestController
@RequestMapping("/sync")
@RequiredArgsConstructor
@AuthCheck(mustRole = UserRoleEnum.ADMIN)
public class SyncController {

    private final FullSyncPostToEs fullSyncPostToEs;

    private final SyncProperties syncProperties;

    private final SensitiveWordManager sensitiveWordManager;

    private final PostEsService postEsService;

    /**
     * 手动触发全量同步（重建索引兜底）
     */
    @PostMapping("/full")
    public BaseResponse<Long> fullSync() {
        return ResultUtils.success(fullSyncPostToEs.run());
    }

    /**
     * 查看当前同步方案开关状态
     */
    @GetMapping("/status")
    public BaseResponse<Map<String, Object>> status() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("dualWrite", syncProperties.isDualWrite());
        status.put("incSyncEnabled", syncProperties.isIncSyncEnabled());
        status.put("incWindowMinutes", syncProperties.getIncWindowMinutes());
        status.put("incBatchSize", syncProperties.getIncBatchSize());
        status.put("esWriteFailureCount", postEsService.getWriteFailureCount());
        return ResultUtils.success(status);
    }

    /**
     * 敏感词库热更新
     */
    @PostMapping("/reload/words")
    public BaseResponse<Integer> reloadSensitiveWords() {
        sensitiveWordManager.load();
        return ResultUtils.success(sensitiveWordManager.wordCount());
    }
}
