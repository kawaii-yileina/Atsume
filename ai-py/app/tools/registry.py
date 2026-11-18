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
                "sourceScriptName": {"type": "string", "description": "修复已有源时必填的脚本名"},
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

    def _review(self, arguments: dict[str, Any]) -> str:
        """脚本安全审查：同步调用审核模型，结果只读，不写脚本源。"""
        content = str(arguments.get("scriptContent") or "").strip()
        if not content:
            return "审查失败：scriptContent 不能为空。"
        if self.llm_registry is None:
            return "审查暂不可用：未配置模型。"
        try:
            safe, reasons, model = review_script(self.llm_registry, content)
            result = {"safe": safe, "reasons": reasons, "model": model}
            self.last_tool = "reviewScript"
            self.last_result = result
            self._audit("reviewScript", arguments, result, True)
            return _to_text(result)
        except Exception as exc:
            logger.exception("review script failed")
            self._audit("reviewScript", arguments, {"error": str(exc)}, False)
            return f"审查失败：{type(exc).__name__}"

    def _create_task(self, arguments: dict[str, Any]) -> str:
        """创建异步脚本任务：只做入参与并发校验，实际执行交给后台线程池。"""
        if self.studio_store is None or self.executor is None:
            return "脚本任务暂不可用：服务未初始化。"
        if self.user_id <= 0:
            return "创建任务失败：请先登录。"
        target_url = str(arguments.get("targetUrl") or "").strip()
        if not target_url:
            return "创建任务失败：targetUrl 不能为空。"
        kind = str(arguments.get("kind") or "NEW").upper()
        if kind not in {"NEW", "FIX"}:
            kind = "NEW"
        source_script_name = str(arguments.get("sourceScriptName") or "").strip()
        if kind == "FIX" and not source_script_name:
            return "创建任务失败：修复任务必须指定 sourceScriptName。"
        if self.studio_store.count_active_tasks(self.user_id) > 0:
            return "创建任务失败：已有进行中的脚本任务，请稍后再试。"
        visibility = str(arguments.get("visibility") or "PRIVATE").upper()
        if visibility not in {"PRIVATE", "PUBLIC"}:
            visibility = "PRIVATE"
        task = self.studio_store.create_task(
            self.user_id,
            kind,
            target_url,
            str(arguments.get("requirement") or ""),
            visibility,
            source_script_name=source_script_name,
        )
        self.executor.submit(run_script_task, self.studio_store, self.llm_registry,
                             self.client, task.id)
        result = {"id": task.id, "taskNo": task.task_no, "kind": task.kind,
                  "status": task.status}
        self.last_tool = "createScriptTask"
        self.last_result = result
        self._audit("createScriptTask", arguments, result, True)
        return _to_text(result)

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
