package com.elaina.search.controller.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.elaina.search.common.BaseResponse;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.common.ResultUtils;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.model.entity.script.ScriptSource;
import com.elaina.search.model.enums.ScriptSourceStatusEnum;
import com.elaina.search.model.vo.script.ScriptSourceHistoryVO;
import com.elaina.search.model.vo.script.ScriptSourceVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.service.script.ScriptSourceService;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 脚本源维护入口：脚本内容查看/编辑、状态、图片代理。
 *
 * @author elaina
 */
@RestController
@RequestMapping("/script/sources")
@RequiredArgsConstructor
public class ScriptSourceController {

    private final ScriptSourceService scriptSourceService;

    private final ScriptRegistry scriptRegistry;

    /**
     * 导入外部脚本：内容先经过元数据和静态扫描校验，再写入本机脚本源。
     *
     * 同名时由调用方显式传 overwrite=true；覆盖前服务会保留旧内容快照。
     */
    @PostMapping("/import")
    public BaseResponse<ScriptSourceVO> importScript(@RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("content");
        if (!(raw instanceof String content) || content.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "content 不能为空");
        }
        boolean overwrite = body != null && Boolean.TRUE.equals(body.get("overwrite"));
        ScriptSource source = scriptSourceService.importScript(content, overwrite);
        scriptRegistry.reload();
        return ResultUtils.success(scriptSourceService.toVo(source));
    }

    @GetMapping("/{id}/content")
    public BaseResponse<Map<String, Object>> getContent(@PathVariable long id) {
        ScriptSource source = scriptSourceService.requireEditable(id);
        return ResultUtils.success(Map.<String, Object>of(
                "id", source.getId(),
                "scriptName", source.getScriptName(),
                "displayName", source.getDisplayName() == null ? "" : source.getDisplayName(),
                "content", source.getContent() == null ? "" : source.getContent()));
    }

    @PutMapping("/{id}/content")
    public BaseResponse<Boolean> updateContent(@PathVariable long id,
                                               @RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("content");
        if (!(raw instanceof String content) || content.isBlank()) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "content 不能为空");
        }
        boolean updated = scriptSourceService.updateContent(id, content);
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }

    /**
     * 源码历史列表（新的在前，不含全文）。
     */
    @GetMapping("/{id}/history")
    public BaseResponse<List<ScriptSourceHistoryVO>> history(
            @PathVariable long id,
            @RequestParam(defaultValue = "20") int limit) {
        return ResultUtils.success(scriptSourceService.listHistory(id, limit));
    }

    /**
     * 单份历史详情（含全文），用于恢复前预览。
     */
    @GetMapping("/{id}/history/{historyId}")
    public BaseResponse<ScriptSourceHistoryVO> historyDetail(
            @PathVariable long id,
            @PathVariable long historyId) {
        return ResultUtils.success(scriptSourceService.getHistory(id, historyId));
    }

    /**
     * 回退到指定历史版本：先给当前内容留快照，再按校验规则写回并热重载。
     */
    @PostMapping("/{id}/rollback")
    public BaseResponse<Boolean> rollback(@PathVariable long id,
                                          @RequestParam long historyId) {
        boolean rolledBack = scriptSourceService.rollback(id, historyId);
        if (rolledBack) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(rolledBack);
    }

    @PutMapping("/{id}/status")
    public BaseResponse<Boolean> updateStatus(@PathVariable long id,
                                              @RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("status");
        ScriptSourceStatusEnum status = raw instanceof String text
                ? ScriptSourceStatusEnum.getEnumByValue(text) : null;
        if (status == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "status 只能为 ACTIVE 或 DISABLED");
        }
        boolean updated = scriptSourceService.updateStatus(id, status);
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }

    @DeleteMapping("/{id}")
    public BaseResponse<Boolean> delete(@PathVariable long id) {
        boolean deleted = scriptSourceService.delete(id);
        if (deleted) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(deleted);
    }

    @PutMapping("/{id}/image-proxy")
    public BaseResponse<Boolean> updateImageProxy(@PathVariable long id,
                                                  @RequestBody Map<String, Object> body) {
        boolean updated;
        Object flag = body == null ? null : body.get("imageProxy");
        if (flag instanceof Boolean imageProxy) {
            // 脚本级开关：代理该脚本返回的全部图片
            updated = scriptSourceService.updateImageProxyFlag(id, imageProxy);
        } else {
            Object raw = body == null ? null : body.get("imageProxyHosts");
            if (raw != null && !(raw instanceof List<?>)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "imageProxyHosts 必须是数组");
            }
            List<String> hosts = new ArrayList<>();
            if (raw instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null) {
                        hosts.add(String.valueOf(item));
                    }
                }
            }
            updated = scriptSourceService.updateImageProxyHosts(id, hosts);
        }
        if (updated) {
            scriptRegistry.reload();
        }
        return ResultUtils.success(updated);
    }
}
