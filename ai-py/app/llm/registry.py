import logging
import threading
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from langchain_openai import ChatOpenAI
from sqlalchemy import Boolean, DateTime, Float, Integer, String, Text, select
from sqlalchemy.orm import Mapped, mapped_column, sessionmaker

from app.config import Settings
from app.memory.store import Base
from app.support.cipher import CredentialCipher


logger = logging.getLogger(__name__)


ROLE_TEXTS = {
    "doctor": "脚本生成/修订",
    "reviewer": "脚本安全审核",
    "quality": "脚本质量评估",
    "reranker": "搜索结果重排",
}


class LlmConfigRow(Base):
    __tablename__ = "llm_config"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    role: Mapped[str] = mapped_column(String(32), unique=True, index=True)
    base_url: Mapped[str] = mapped_column(String(512))
    api_key_cipher: Mapped[str | None] = mapped_column(Text, nullable=True)
    model: Mapped[str] = mapped_column(String(128))
    temperature: Mapped[float] = mapped_column(Float, default=0.2)
    max_tokens: Mapped[int] = mapped_column(Integer, default=4096)
    timeout_seconds: Mapped[int] = mapped_column(Integer, default=120)
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)
    update_time: Mapped[datetime] = mapped_column(
        DateTime, default=datetime.now, onupdate=datetime.now
    )


@dataclass
class ResolvedLlmConfig:
    role: str
    base_url: str
    api_key: str
    model: str
    temperature: float
    max_tokens: int
    timeout_seconds: int
    enabled: bool
    source: str


class LlmRegistry:
    def __init__(self, settings: Settings, engine: Any = None) -> None:
        self.settings = settings
        self.engine = engine
        self._session_factory = (
            sessionmaker(bind=engine, expire_on_commit=False) if engine is not None else None
        )
        self._lock = threading.Lock()
        self._clients: dict[str, ChatOpenAI] = {}
        self._cipher = CredentialCipher(settings.credential_key)

    def refresh(self) -> None:
        with self._lock:
            self._clients.clear()

    def resolve(self, role: str) -> ResolvedLlmConfig:
        row = self._select(role)
        if row is not None:
            api_key = ""
            if row.api_key_cipher:
                try:
                    api_key = self._cipher.decrypt(row.api_key_cipher)
                except Exception:
                    logger.warning("decrypt llm api key failed, role=%s", role)
            return ResolvedLlmConfig(
                role=role,
                base_url=row.base_url,
                api_key=api_key,
                model=row.model,
                temperature=float(row.temperature or 0.2),
                max_tokens=int(row.max_tokens or 4096),
                timeout_seconds=int(row.timeout_seconds or 120),
                enabled=bool(row.enabled),
                source="DB",
            )
        return ResolvedLlmConfig(
            role=role,
            base_url=self.settings.llm_base_url,
            api_key=self.settings.llm_api_key,
            model=self.settings.llm_model,
            temperature=self.settings.llm_temperature,
            max_tokens=self.settings.llm_max_tokens,
            timeout_seconds=120,
            enabled=bool(self.settings.llm_api_key),
            source="CONFIG",
        )

    def client(self, role: str) -> ChatOpenAI | None:
        config = self.resolve(role)
        if not config.enabled or not config.api_key:
            return None
        with self._lock:
            cached = self._clients.get(role)
            if cached is not None:
                return cached
            client = ChatOpenAI(
                base_url=config.base_url,
                api_key=config.api_key,
                model=config.model,
                temperature=config.temperature,
                max_tokens=config.max_tokens,
                timeout=config.timeout_seconds,
                max_retries=1,
            )
            self._clients[role] = client
            return client

    def complete(self, role: str, system: str, user: str) -> tuple[str, str]:
        client = self.client(role)
        if client is None:
            raise RuntimeError(f"LLM role unavailable: {role}")
        response = client.invoke(
            [
                {"role": "system", "content": system},
                {"role": "user", "content": user},
            ]
        )
        return _text(response.content), self.resolve(role).model

    def list_configs(self) -> list[dict[str, Any]]:
        result = []
        for role, text in ROLE_TEXTS.items():
            config = self.resolve(role)
            result.append(
                {
                    "role": role,
                    "roleText": text,
                    "baseUrl": config.base_url,
                    "model": config.model,
                    "temperature": config.temperature,
                    "maxTokens": config.max_tokens,
                    "timeoutSeconds": config.timeout_seconds,
                    "enabled": config.enabled,
                    "apiKeyMasked": _mask(config.api_key),
                    "source": config.source,
                }
            )
        return result

    def save_config(self, role: str, payload: dict[str, Any]) -> None:
        if role not in ROLE_TEXTS:
            raise ValueError("LLM 角色不合法")
        if self.engine is None:
            raise RuntimeError("数据库未启用，无法保存 LLM 配置")
        with self.engine.begin() as conn:
            existing = conn.execute(
                select(LlmConfigRow).where(LlmConfigRow.role == role)
            ).scalar_one_or_none()
            api_key = (payload.get("apiKey") or "").strip()
            if api_key and not self._cipher.enabled:
                raise RuntimeError("凭据加密未启用，无法保存 API Key")
            if existing is None:
                if not api_key:
                    raise ValueError("首次配置必须提供 API Key")
                conn.execute(
                    LlmConfigRow.__table__.insert().values(
                        role=role,
                        base_url=payload["baseUrl"].strip(),
                        api_key_cipher=self._cipher.encrypt(api_key),
                        model=payload["model"].strip(),
                        temperature=float(payload.get("temperature", 0.2)),
                        max_tokens=int(payload.get("maxTokens", 4096)),
                        timeout_seconds=int(payload.get("timeoutSeconds", 120)),
                        enabled=bool(payload.get("enabled", True)),
                    )
                )
            else:
                values = {
                    "base_url": payload["baseUrl"].strip(),
                    "model": payload["model"].strip(),
                    "temperature": float(payload.get("temperature", 0.2)),
                    "max_tokens": int(payload.get("maxTokens", 4096)),
                    "timeout_seconds": int(payload.get("timeoutSeconds", 120)),
                    "enabled": bool(payload.get("enabled", True)),
                }
                if api_key:
                    values["api_key_cipher"] = self._cipher.encrypt(api_key)
                conn.execute(
                    LlmConfigRow.__table__.update()
                    .where(LlmConfigRow.role == role)
                    .values(**values)
                )
        self.refresh()

    def reset_config(self, role: str) -> None:
        if role not in ROLE_TEXTS:
            raise ValueError("LLM 角色不合法")
        if self.engine is None:
            raise RuntimeError("数据库未启用，无法重置 LLM 配置")
        with self.engine.begin() as conn:
            conn.execute(LlmConfigRow.__table__.delete().where(LlmConfigRow.role == role))
        self.refresh()

    def _select(self, role: str) -> LlmConfigRow | None:
        if self._session_factory is None:
            return None
        try:
            with self._session_factory() as session:
                return session.scalar(
                    select(LlmConfigRow).where(LlmConfigRow.role == role)
                )
        except Exception:
            logger.warning("read llm config failed, role=%s", role, exc_info=True)
            return None


def _text(content: Any) -> str:
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return "".join(
            item.get("text", "")
            for item in content
            if isinstance(item, dict) and item.get("type") == "text"
        )
    return str(content or "")


def _mask(api_key: str) -> str:
    if not api_key:
        return "未配置"
    if len(api_key) <= 4:
        return "****"
    return "****" + api_key[-4:]

