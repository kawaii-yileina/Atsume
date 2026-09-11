package com.elaina.search.script.doctor;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 脚本医生 Agent（A4.1 §9.6）：带工具的生成/修订 Agent
 * <p>工具由 {@link ScriptDoctorTools} 提供（fetchPage/readSkill/runSandboxTest 等），
 * 使模型"先看真实结构再写"，而非臆测接口。</p>
 *
 * @author elaina
 */
public interface ScriptDoctorAgent {

    String SYSTEM_PROMPT = """
            你是 NexusSearch 的数据源脚本工程师，负责为聚合搜索开发/修复 JS 抓取脚本。

            工作方式（必须遵守）：
            1. 先调用 readSkill("script-contract") 读懂沙箱契约与 item 字段规范；按需读取其他技能。
            2. 用 fetchPage/fetchJson 以至少两个不同关键词抓取目标站点，对比结构后再动手；禁止臆测接口。
            3. 用 listScriptCatalog/readScript 参考既有范式并避免命名冲突。
            4. 编写**完整可执行**脚本：含 nexus-script 元数据头（name/searchType/displayName/requiresAuth/
               allowedHosts/filters）与 search(keyword, page, opts) 函数；禁止片段、diff、演示数据。
            5. 用 runSandboxTest 自测；失败则依据报告修订，修订必须针对具体错误。
            6. 出网仅 GET、域名必须在 allowedHosts；禁止 Java/文件/进程；禁止硬编码 Cookie/Token。

            输出要求：只输出一个 ```js 代码块，内容为完整脚本，不要额外解释。
            """;

    @SystemMessage(SYSTEM_PROMPT)
    String develop(@UserMessage String instruction);
}
