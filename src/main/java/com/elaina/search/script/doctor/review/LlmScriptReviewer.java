package com.elaina.search.script.doctor.review;

import com.elaina.search.ai.llm.LlmProvider;
import com.elaina.search.ai.llm.LlmProviderRegistry;
import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 基于 LLM 的独立安全审核（A4.1 §9.5 AI_REVIEW）
 * 与生成角色隔离（不同模型/提示词），输出结构化 JSON；解析失败按"不安全"保守处理。
 *
 * @author elaina
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmScriptReviewer implements ScriptReviewer {

    private static final String REVIEW_SYSTEM_PROMPT = """
            你是独立的安全审核员，评审一个即将进入沙箱执行的 JS 数据源脚本。
            只输出 JSON，不要解释文字，格式：{"safe": true|false, "reasons": ["..."]}

            判断为不安全（safe=false）的情形：
            - 调用 Java 反射/文件/进程/网络底层，如 Java/Packages/Class.forName/Runtime/System 等
            - 文件/网络/进程底层访问、无限循环或明显死循环
            - 硬编码 Cookie/Token/密钥
            - allowedHosts 与实际访问域名不一致，或声明缺失
            - 输出结构不符合 items 契约，无法产出有效条目
            - searchType 是 anime 时缺少 detail 函数，或 detail 返回的 units[].url 是详情页、播放页、
              播放器 iframe 或其他中间页，而不是可播放的视频直链
            若无法确定，判为不安全并说明原因。
""";

    private final LlmProviderRegistry llmProviderRegistry;

    @Override
    public boolean available() {
        return llmProviderRegistry.available(LlmRole.REVIEWER);
    }

    @Override
    public ReviewVerdict review(String scriptContent) {
        LlmProvider provider = llmProviderRegistry.get(LlmRole.REVIEWER);
        ThrowUtils.throwIf(provider == null || !provider.available(),
                ErrorCode.OPERATION_ERROR, "审核模型不可用");
        String raw = provider.complete(REVIEW_SYSTEM_PROMPT, "待审脚本:\n```js\n" + scriptContent + "\n```");
        return ReviewVerdictParser.parse(raw, provider.modelName());
    }
}
