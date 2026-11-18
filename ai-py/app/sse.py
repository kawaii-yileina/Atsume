import json
from typing import Any


def format_sse(event: str, data: Any) -> str:
    """把一次 SSE 事件编码成 Java SseEmitter 兼容的文本。"""
    payload = json.dumps(data, ensure_ascii=False) if event == "done" else str(data)
    lines = payload.splitlines() or [""]
    body = "".join(f"data: {line}\n" for line in lines)
    return f"event: {event}\n{body}\n"
