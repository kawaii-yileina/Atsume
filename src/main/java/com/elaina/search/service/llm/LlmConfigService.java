package com.elaina.search.service.llm;

import java.util.List;

import com.elaina.search.ai.llm.LlmRole;
import com.elaina.search.ai.llm.ResolvedLlmConfig;
import com.elaina.search.model.dto.llm.LlmConfigUpdateRequest;
import com.elaina.search.model.vo.script.LlmConfigVO;

/**
 * LLM 角色配置服务（A4.1）：配置文件默认 + 数据库覆盖 + 运行时生效
 *
 * @author elaina
 */
public interface LlmConfigService {

    /**
     * 解析角色最终生效配置（DB 覆盖 > 配置文件 > atsume.ai 回退）
     */
    ResolvedLlmConfig resolve(LlmRole role);

    /**
     * 列出各角色配置（API Key 脱敏）
     */
    List<LlmConfigVO> list();

    /**
     * 保存/覆盖角色配置（apiKey 加密存储；留空则保留原值）
     */
    void save(LlmRole role, LlmConfigUpdateRequest request);

    /**
     * 删除角色 DB 覆盖，回退配置文件
     */
    void reset(LlmRole role);
}
