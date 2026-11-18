-- =====================================================
-- A9 初始化 reranker LLM 角色（可重复执行）
-- 目标库：nexus_search
-- 说明：
--   优先复用已有 doctor 角色的 provider、model、加密 API Key；
--   已有 reranker 配置时不覆盖。
-- =====================================================
USE nexus_search;

INSERT INTO llm_config
    (role, base_url, api_key_cipher, model, temperature, max_tokens,
     timeout_seconds, enabled, create_time, update_time)
SELECT 'reranker', base_url, api_key_cipher, model, 0.2, 4096, 120, enabled,
       CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM llm_config
WHERE role = 'doctor'
  AND NOT EXISTS (SELECT 1 FROM llm_config WHERE role = 'reranker');
