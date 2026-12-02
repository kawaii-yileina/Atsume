package com.elaina.search.ai.tools;

import com.elaina.search.model.dto.script.ScriptDevTaskCreateRequest;
import com.elaina.search.model.vo.script.ScriptDevTaskVO;
import com.elaina.search.script.model.ScriptRegistry;
import com.elaina.search.script.model.ScriptTargetMatcher;
import com.elaina.search.service.script.ScriptDevAppService;
import com.elaina.search.service.script.ScriptSourceService;

import org.apache.commons.lang3.StringUtils;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 脚本工坊对话工具：让用户用一句话发起"接入新源 / 修复失效源"
 * 只负责建异步任务并返回任务号；生成-审核-测试闭环由 ScriptWorkflowOrchestrator 完成。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ScriptStudioTools {

    private final ScriptDevAppService scriptDevAppService;

    private final ScriptSourceService scriptSourceService;

    private final ScriptRegistry scriptRegistry;

    @Tool("开发新数据源脚本或修复失效脚本：AI 会生成/修复抓取脚本并自动静态扫描、安全审核、沙箱实测，"
            + "产出后可在「脚本工坊」查看并启用。适合「帮我接入 XXX 网站」「某个源挂了/抓不到」类请求")
    public String developOrFixSource(@ToolMemoryId String sessionId,
                                     @P("目标站点地址，如 https://example.com") String targetUrl,
                                     @P("需求：要抓取的内容与筛选维度，如“cosplay 图集，按角色标签筛选”") String requirement) {
        if (StringUtils.isBlank(targetUrl)) {
            return "请提供目标站点地址";
        }
        try {
            ScriptDevTaskCreateRequest request = new ScriptDevTaskCreateRequest();
            request.setTargetUrl(targetUrl.trim());
            request.setRequirement(StringUtils.trimToEmpty(requirement));
            // 目标地址已有生效源 → 视为修复，否则新建；桌面版脚本完成后直接可启用。
            // 内置源不在 script_source 表里，还要查注册表，否则修复会被当成新建。
            String existingName = scriptSourceService.listActive().stream()
                    .filter(source -> targetUrl.trim().equals(source.getSourceUrl()))
                    .map(source -> source.getScriptName())
                    .findFirst()
                    .orElseGet(() -> ScriptTargetMatcher.findScriptName(
                            scriptRegistry.getDefinitions(), targetUrl));
            if (StringUtils.isNotBlank(existingName)) {
                request.setKind("FIX");
                request.setSourceScriptName(existingName);
            } else {
                request.setKind("NEW");
            }
            ScriptDevTaskVO task = scriptDevAppService.createTask(request);
            return "已提交脚本开发任务，任务号 " + task.getTaskNo()
                    + "（异步执行，可在「脚本工坊」查看进度；完成后可直接启用）";
        } catch (RuntimeException e) {
            log.warn("developOrFixSource failed, reason={}", e.getMessage());
            return "提交失败: " + e.getMessage();
        }
    }
}
