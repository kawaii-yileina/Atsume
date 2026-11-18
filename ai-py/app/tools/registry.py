import logging
from typing import Any

from app.memory.store import SqlStore
from app.studio.agent import review_script
from app.studio.pipeline import run_script_task
from app.tools.client import ToolClient, ToolError, ToolUnavailable


logger = logging.getLogger(__name__)


TOOL_SPECS: list[dict[str, Any]] = [
    {
        "name": "searchByType",
        "description": "按数据类型搜索。支持 web、post、user、picture、illustration、album 等类型。",
        "parameters": {
            "type": "object",
            "properties": {
                "keyword": {"type": "string", "description": "搜索词，最长 100 字"},
                "searchType": {"type": "string", "description": "数据类型"},
                "page": {"type": "integer", "default": 1},
                "pageSize": {"type": "integer", "default": 20, "maximum": 20},
            },
            "required": ["keyword", "searchType"],
        },
    },
    {
        "name": "listSources",
        "description": "列出当前可用的数据源及健康状态。",
        "parameters": {
            "type": "object",
            "properties": {"searchType": {"type": "string"}},
        },
    },
    {
        "name": "listScripts",
        "description": "列出当前用户可用的脚本数据源。",
        "parameters": {"type": "object", "properties": {}},
    },
    {
        "name": "reloadScript",
        "description": "热重载一个脚本源。写操作，只调用一次，不要自动重试。",
        "parameters": {
            "type": "object",
            "properties": {"name": {"type": "string"}},
            "required": ["name"],
        },
    },
    {
        "name": "listSubscriptions",
        "description": "查看当前用户的订阅列表。",
        "parameters": {"type": "object", "properties": {}},
    },
    {
        "name": "addSubscription",
        "description": "新增订阅。写操作，重复订阅会返回已有订阅号。",
        "parameters": {
            "type": "object",
            "properties": {
                "searchType": {"type": "string"},
                "keyword": {"type": "string"},
            },
            "required": ["searchType", "keyword"],
        },
    },
    {
        "name": "getTasteProfile",
        "description": "查看当前用户的口味画像标签和关键词。",
        "parameters": {"type": "object", "properties": {}},
    },
    {
        "name": "removeSubscription",
        "description": "Remove one subscription by id.",
        "parameters": {
            "type": "object",
            "properties": {"id": {"type": "integer"}},
            "required": ["id"],
        },
    },
    {
        "name": "clearTasteProfile",
        "description": "Clear the current user's taste profile.",
        "parameters": {"type": "object", "properties": {}},
    },
    {
        "name": "reviewScript",
        "description": "Review a data-source script for safety and contract compliance.",
        "parameters": {
            "type": "object",
            "properties": {"scriptContent": {"type": "string"}},
            "required": ["scriptContent"],
        },
    },
    {
        "name": "diagnoseScriptSource",
        "description": "Diagnose a registered script source and return health details.",
        "parameters": {
            "type": "object",
            "properties": {"scriptName": {"type": "string"}},
            "required": ["scriptName"],
        },
    },
    {
        "name": "discoverNewContent",
        "description": "Discover new illustration/album content by taste profile or keyword.",
        "parameters": {
            "type": "object",
            "properties": {"keywordHint": {"type": "string"}},
        },
    },
    {
        "name": "createScriptTask",
        "description": "Create an asynchronous script development or repair task.",
        "parameters": {
            "type": "object",
            "properties": {
                "kind": {"type": "string", "default": "NEW"},
                "targetUrl": {"type": "string"},
                "requirement": {"type": "string"},
                "visibility": {"type": "string", "default": "PRIVATE"},
            },
            "required": ["targetUrl"],
        },
    },
    {
        "name": "addFavorite",
        "description": "收藏一条内容。写操作，重复收藏按成功处理。",
        "parameters": {
            "type": "object",
            "properties": {
                "contentType": {"type": "string"},
                "contentKey": {"type": "string"},
                "source": {"type": "string"},
                "title": {"type": "string"},
                "coverUrl": {"type": "string"},
                "detailUrl": {"type": "string"},
                "tags": {"type": "array", "items": {"type": "string"}},
            },
            "required": ["contentType", "contentKey", "source", "title"],
        },
    },
    {
        "name": "saveCandidates",
        "description": "保存一批发现候选，单次最多 20 条。",
        "parameters": {
            "type": "object",
            "properties": {
                "keyword": {"type": "string"},
                "candidates": {"type": "array", "items": {"type": "object"}},
            },
            "required": ["keyword", "candidates"],
        },
    },
]


class ToolRegistry:
    def __init__(self, client: ToolClient, store: Any, session_key: str, user_id: int,
                 trace_id: str, llm_registry: Any = None, studio_store: Any = None,
                 executor: Any = None):
        self.client = client
        self.store = store
        self.session_key = session_key
        self.user_id = user_id
        self.trace_id = trace_id
        self.llm_registry = llm_registry
        self.studio_store = studio_store
        self.executor = executor
        self.last_result: Any = None
        self.last_tool = ""

    def execute(self, name: str, arguments: dict[str, Any]) -> str:
        self.last_result = None
        if name == "reviewScript":
            return self._review(arguments)
        if name == "createScriptTask":
            return self._create_task(arguments)
        try:
            result = self.client.call(
                name, arguments, self.user_id, self.trace_id, self.session_key
            )
            self.last_tool = name
            self.last_result = result
            self._audit(name, arguments, result, True)
            return _to_text(result)
        except ToolError as exc:
            logger.warning("tool rejected, name=%s code=%s", name, exc.code)
            self._audit(name, arguments, {"error": exc.message}, False)
            return f"工具调用失败（{exc.code}）：{exc.message}"
        except ToolUnavailable as exc:
            logger.warning("tool unavailable, name=%s reason=%s", name, exc)
            self._audit(name, arguments, {"error": str(exc)}, False)
            return f"该工具暂不可用：{exc}"

    def _audit(self, name: str, arguments: dict[str, Any], result: Any, success: bool) -> None:
        if not isinstance(self.store, SqlStore):
            return
        try:
            self.store.record_tool_call(
                self.session_key, self.user_id, name, arguments, result, success, self.trace_id
            )
        except Exception:
            logger.exception("record tool audit failed, tool=%s", name)


def _to_text(result: Any) -> str:
    if result is None:
        return "工具没有返回数据。"
    if isinstance(result, (str, int, float, bool)):
        return str(result)
    import json

    return json.dumps(result, ensure_ascii=False)[:12000]
