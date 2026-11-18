from functools import lru_cache
from pathlib import Path

from pydantic_settings import (
    BaseSettings,
    PydanticBaseSettingsSource,
    SettingsConfigDict,
    YamlConfigSettingsSource,
)


LOCAL_CONFIG = Path(__file__).resolve().parents[1] / "config.local.yaml"


class Settings(BaseSettings):
    """nexus-ai-py 配置：优先读取 config.local.yaml，其次读取 AI_PY_* 环境变量。"""

    model_config = SettingsConfigDict(env_prefix="AI_PY_", extra="ignore")

    app_name: str = "nexus-ai-py"
    port: int = 8107
    log_level: str = "INFO"

    database_url: str = (
        "mysql+pymysql://root:123456@127.0.0.1:3308/nexus_search?charset=utf8mb4"
    )
    database_enabled: bool = True
    credential_key: str = ""
    internal_token: str = ""

    java_base_url: str = "http://127.0.0.1:8101"
    tool_http_timeout_seconds: float = 20.0

    llm_base_url: str = "https://open.bigmodel.cn/api/paas/v4"
    llm_api_key: str = ""
    llm_model: str = "glm-4-flash"
    llm_temperature: float = 0.3
    llm_max_tokens: int = 16384
    llm_max_rounds: int = 4

    @classmethod
    def settings_customise_sources(
        cls,
        settings_cls: type[BaseSettings],
        init_settings: PydanticBaseSettingsSource,
        env_settings: PydanticBaseSettingsSource,
        dotenv_settings: PydanticBaseSettingsSource,
        file_secret_settings: PydanticBaseSettingsSource,
    ) -> tuple[PydanticBaseSettingsSource, ...]:
        sources: list[PydanticBaseSettingsSource] = []
        if LOCAL_CONFIG.exists():
            sources.append(YamlConfigSettingsSource(settings_cls, yaml_file=LOCAL_CONFIG))
        sources.extend([init_settings, env_settings, dotenv_settings, file_secret_settings])
        return tuple(sources)


@lru_cache
def get_settings() -> Settings:
    return Settings()
