package com.elaina.search.ai.tools;
import com.elaina.search.script.doctor.pipeline.ScriptDevelopmentPipeline;

import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptSourceService;
import com.elaina.search.service.personal.TasteProfileService;

import cn.hutool.core.util.StrUtil;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本工坊对话工具：让用户用一句话发起"接入新源 / 修复失效源"
 * 只负责建异步任务并返回任务号；生成-审核-测试闭环由 ScriptDevelopmentPipeline 完成。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptStudioTools {

    private final ScriptDevAppService scriptDevAppService;

    private final ScriptSourceService scriptSourceService;

    private final TasteProfileService tasteProfileService;

    @Tool("开发新数据源脚本或修复失效脚本：AI 会生成/修复抓取脚本并自动静态扫描、安全审核、沙箱实测，"
            + "产出后可在「脚本工坊」查看并启用。适合「帮我接入 XXX 网站」「某个源挂了/抓不到」类请求")
    public String developOrFixSource(@ToolMemoryId String sessionId,
                                     @P("目标站点地址，如 https://example.com") String targetUrl,
                                     @P("需求：要抓取的内容与筛选维度，如“cosplay 图集，按角色标签筛选”") String requirement,
                                     @P("可见性：PRIVATE（默认，仅自己）或 PUBLIC（公开需管理员审核）") String visibility) {
        Long userId = tasteProfileService.resolveUserIdFromSession(sessionId);
        if (userId == null) {
            return "无法识别当前用户，请先登录后再试";
        }
        if (StrUtil.isBlank(targetUrl)) {
            return "请提供目标站点地址";
        }
        try {
            ScriptDevTaskCreateRequest request = new ScriptDevTaskCreateRequest();
            request.setTargetUrl(targetUrl.trim());
            request.setRequirement(StrUtil.trimToEmpty(requirement));
            request.setVisibility(StrUtil.blankToDefault(StrUtil.trim(visibility), "PRIVATE"));
            // 目标地址已有生效源 → 视为修复，否则新建
            boolean exists = scriptSourceService.listActive().stream()
                    .anyMatch(source -> targetUrl.trim().equals(source.getSourceUrl()));
            request.setKind(exists ? "FIX" : "NEW");
            ScriptDevTaskVO task = scriptDevAppService.createTask(userId, request);
            return "已提交脚本开发任务，任务号 " + task.getTaskNo()
                    + "（异步执行，可在「脚本工坊」查看进度；私有源完成后可自助启用，公开需管理员审核）";
        } catch (RuntimeException e) {
            log.warn("developOrFixSource failed, userId={}, reason={}", userId, e.getMessage());
            return "提交失败: " + e.getMessage();
        }
    }
}
