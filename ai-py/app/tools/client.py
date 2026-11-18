import logging
from typing import Any

import httpx

from app.config import Settings


logger = logging.getLogger(__name__)


class ToolError(RuntimeError):
    def __init__(self, code: int, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


class ToolUnavailable(RuntimeError):
    pass


class ToolClient:
    """单体工具 HTTP 客户端，只调用 Java 单体内部接口，不直连数据库。"""

    def __init__(self, settings: Settings, transport: httpx.BaseTransport | None = None) -> None:
        self.settings = settings
        self._transport = transport
        self._url = f"{settings.java_base_url.rstrip('/')}/api/internal/tools/call"

    def call(
        self,
        tool: str,
        payload: dict[str, Any],
        user_id: int,
        trace_id: str = "",
        session_key: str = "",
    ) -> Any:
        headers = {
            "X-Internal-Token": self.settings.internal_token,
            "X-User-Id": str(user_id),
            "X-Trace-Id": trace_id,
        }
        body = {"tool": tool, "payload": payload}
        try:
            with httpx.Client(timeout=self.settings.tool_http_timeout_seconds,
                             transport=self._transport) as client:
                response = client.post(self._url, json=body, headers=headers)
        except httpx.HTTPError as exc:
            logger.warning(
                "tool http failed, tool=%s user=%s session=%s reason=%s",
                tool,
                user_id,
                session_key,
                type(exc).__name__,
            )
            raise ToolUnavailable(f"工具服务不可用: {type(exc).__name__}") from exc
        if response.status_code != 200:
            raise ToolUnavailable(f"工具服务返回 HTTP {response.status_code}")
        try:
            data = response.json()
        except ValueError as exc:
            raise ToolUnavailable("工具服务返回非 JSON 响应") from exc
        code = int(data.get("code", -1))
        if code != 0:
            raise ToolError(code, str(data.get("message") or "工具调用失败"))
        return data.get("data")
