import json
import logging
from typing import Any

from fastapi import APIRouter, Depends, Header, HTTPException, Request
from pydantic import BaseModel, Field

from app.config import get_settings
from app.llm.registry import LlmRegistry
from app.studio.agent import REVIEW_SYSTEM_PROMPT, extract_json, review_script
from app.studio.models import (
    REV_APPLIED,
    REV_PENDING_ADMIN,
    REV_READY,
    REV_REJECTED,
    SOURCE_ACTIVE,
    SOURCE_DISABLED,
)
from app.studio.pipeline import run_script_task
from app.studio.store import StudioStore
from app.support.prompt import wrap_untrusted
from app.tools.client import ToolClient


logger = logging.getLogger(__name__)
settings = get_settings()
router = APIRouter()


def ok(data: Any) -> dict[str, Any]:
    return {"code": 0, "data": data, "message": "ok"}


def fail(status: int, message: str) -> None:
    raise HTTPException(status_code=status, detail=message)


def require_internal(x_internal_token: str | None = Header(default=None)) -> None:
    if settings.internal_token and x_internal_token != settings.internal_token:
        fail(401, "internal token invalid")


def user_id(request: Request) -> int:
    raw = request.headers.get("X-User-Id")
    try:
        return int(raw) if raw else 0
    except ValueError:
        return 0


def require_user(request: Request) -> int:
    uid = user_id(request)
    if uid <= 0:
        fail(401, "login required")
    return uid


def require_admin(request: Request) -> int:
    uid = require_user(request)
    if request.headers.get("X-User-Role", "") != "admin":
        fail(403, "admin required")
    return uid


def studio(request: Request) -> StudioStore:
    return request.app.state.studio_store


def llm(request: Request) -> LlmRegistry:
    return request.app.state.llm_registry


def tools(request: Request) -> ToolClient:
    return request.app.state.tool_client


class ChatRequest(BaseModel):
    sessionId: str = Field(min_length=1, max_length=128)
    message: str = Field(min_length=1, max_length=500)


class ScriptTaskCreate(BaseModel):
    kind: str = "NEW"
    sourceScriptName: str = ""
    targetUrl: str = ""
    requirement: str = ""
    visibility: str = "PRIVATE"


class LlmConfigUpdate(BaseModel):
    baseUrl: str
    model: str
    apiKey: str | None = None
    temperature: float = 0.2
    maxTokens: int = 4096
    timeoutSeconds: int = 120
    enabled: bool = True


class RerankCandidate(BaseModel):
    index: int
    title: str = ""
    snippet: str = ""
    url: str = ""
    source: str = ""
    content: str | None = None


class RerankRequest(BaseModel):
    searchText: str
    level: str = "META"
    candidates: list[RerankCandidate]


@router.get("/api/ai-py/admin/llm/configs")
def list_llm_configs(request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    return ok(llm(request).list_configs())


@router.put("/api/ai-py/admin/llm/configs/{role}")
def save_llm_config(role: str, body: LlmConfigUpdate, request: Request,
                    _: None = Depends(require_internal)):
    require_admin(request)
    try:
        llm(request).save_config(role, body.model_dump())
    except ValueError as exc:
        fail(400, str(exc))
    return ok(True)


@router.delete("/api/ai-py/admin/llm/configs/{role}")
def reset_llm_config(role: str, request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    try:
        llm(request).reset_config(role)
    except ValueError as exc:
        fail(400, str(exc))
    return ok(True)


@router.post("/api/ai-py/admin/llm/reload")
def reload_llm(request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    llm(request).refresh()
    return ok(True)


@router.post("/api/ai-py/script/dev/tasks")
def create_script_task(body: ScriptTaskCreate, request: Request,
                       _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    kind = body.kind if body.kind in {"NEW", "FIX"} else "NEW"
    if kind == "FIX" and not (body.sourceScriptName or "").strip():
        fail(400, "修复任务必须指定要修复的脚本名称")
    if store.count_active_tasks(uid) > 0:
        fail(429, "已有进行中的脚本任务，请稍后重试")
    task = store.create_task(
        uid, kind,
        body.targetUrl, body.requirement,
        body.visibility if body.visibility in {"PRIVATE", "PUBLIC"} else "PRIVATE",
        source_script_name=body.sourceScriptName,
    )
    request.app.state.executor.submit(
        run_script_task, store, llm(request), tools(request), task.id
    )
    return ok(_task(task))


@router.get("/api/ai-py/script/dev/tasks/{task_no}")
def get_script_task(task_no: str, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    task = studio(request).get_task_by_no(task_no)
    if task is None or task.owner_user_id != uid:
        fail(404, "任务不存在")
    return ok(_task(task))


@router.get("/api/ai-py/script/dev/tasks")
def list_script_tasks(request: Request, current: int = 1, pageSize: int = 10,
                      _: None = Depends(require_internal)):
    uid = require_user(request)
    return ok(studio(request).list_tasks(uid, max(1, current), max(1, pageSize)))


@router.post("/api/ai-py/script/dev/tasks/{task_id}/cancel")
def cancel_script_task(task_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    task = store.get_task(task_id)
    if task is None or task.owner_user_id != uid:
        fail(404, "任务不存在")
    if task.status in {"QUEUED", "RUNNING"}:
        store.update_task(task_id, status="CANCELED", stage="CANCELED")
    return ok(True)


@router.post("/api/ai-py/script/dev/tasks/{task_id}/retry")
def retry_script_task(task_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    task = store.get_task(task_id)
    if task is None or task.owner_user_id != uid:
        fail(404, "任务不存在")
    if store.count_active_tasks(uid) > 0:
        fail(429, "已有进行中的脚本任务")
    store.update_task(task_id, status="QUEUED", stage="QUEUED", error_message=None)
    request.app.state.executor.submit(
        run_script_task, store, llm(request), tools(request), task_id
    )
    return ok(True)


@router.get("/api/ai-py/script/revisions")
def list_revisions(request: Request, current: int = 1, pageSize: int = 10,
                   _: None = Depends(require_internal)):
    uid = require_user(request)
    return ok(studio(request).list_revisions(uid, max(1, current), max(1, pageSize)))


@router.get("/api/ai-py/script/revisions/{revision_id}")
def get_revision(revision_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None or row.owner_user_id != uid:
        fail(404, "修订不存在")
    task = store.get_task(row.task_id) if row.task_id else None
    return ok(_revision(row, task))


@router.post("/api/ai-py/script/revisions/{revision_id}/apply")
def apply_revision(revision_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None or row.owner_user_id != uid:
        fail(404, "修订不存在")
    if row.status != REV_READY:
        fail(400, "当前修订不是可应用状态")
    _publish(request, row, "PRIVATE")
    return ok(True)


@router.post("/api/ai-py/script/revisions/{revision_id}/request-public")
def request_public(revision_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None or row.owner_user_id != uid:
        fail(404, "修订不存在")
    if row.status != REV_READY:
        fail(400, "只有可应用修订才能申请公开")
    store.update_revision(revision_id, status=REV_PENDING_ADMIN)
    store.add_event(revision_id, "REQUEST_PUBLIC", "PASS", "申请公开", row.round_no,
                    actor=f"OWNER:{uid}")
    return ok(True)


@router.delete("/api/ai-py/script/revisions/{revision_id}")
def delete_revision(revision_id: int, request: Request, _: None = Depends(require_internal)):
    uid = require_user(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None or row.owner_user_id != uid:
        fail(404, "修订不存在")
    if row.status == REV_APPLIED:
        fail(400, "已生效的修订不能删除")
    store.delete_revision(revision_id)
    return ok(True)


@router.get("/api/ai-py/script/sources")
def list_my_sources(request: Request, _: None = Depends(require_internal)):
    # “我的源”只返回当前用户自己的源；公开源通过搜索来源列表发现，避免把别人的源混进来后误操作
    return ok(studio(request).list_sources(require_user(request)))


@router.get("/api/ai-py/admin/script/revisions")
def admin_list_revisions(current: int = 1, pageSize: int = 10, status: str | None = None,
                         request: Request = None, _: None = Depends(require_internal)):
    require_admin(request)
    return ok(studio(request).list_admin_revisions(max(1, current), max(1, pageSize), status))


@router.get("/api/ai-py/admin/script/revisions/{revision_id}")
def admin_revision_detail(revision_id: int, request: Request,
                          _: None = Depends(require_internal)):
    require_admin(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None:
        fail(404, "修订不存在")
    task = store.get_task(row.task_id) if row.task_id else None
    return ok({"revision": _revision(row, task), "events": store.list_events(revision_id)})


@router.post("/api/ai-py/admin/script/revisions/{revision_id}/ai-review")
def admin_ai_review(revision_id: int, request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None:
        fail(404, "修订不存在")
    safe, reasons, model = review_script(llm(request), row.content)
    store.update_revision(
        revision_id,
        ai_review_status="SAFE" if safe else "UNSAFE",
        ai_review_json=json.dumps({"safe": safe, "reasons": reasons}, ensure_ascii=False),
    )
    store.add_event(revision_id, "AI_REVIEW", "SAFE" if safe else "UNSAFE",
                    "管理员触发 AI 审核", row.round_no, detail=reasons, model=model)
    return ok({"safe": safe, "reasons": reasons, "model": model})


@router.post("/api/ai-py/admin/script/revisions/{revision_id}/approve")
def admin_approve(revision_id: int, request: Request, _: None = Depends(require_internal)):
    admin_id = require_admin(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None:
        fail(404, "修订不存在")
    if row.status != REV_PENDING_ADMIN:
        fail(400, "修订不在待审核状态")
    _publish(request, row, "PUBLIC", actor=f"ADMIN:{admin_id}")
    return ok(True)


@router.post("/api/ai-py/admin/script/revisions/{revision_id}/reject")
def admin_reject(revision_id: int, request: Request, reason: str | None = None,
                 _: None = Depends(require_internal)):
    admin_id = require_admin(request)
    store = studio(request)
    row = store.get_revision(revision_id)
    if row is None:
        fail(404, "修订不存在")
    store.update_revision(revision_id, status=REV_REJECTED)
    store.add_event(revision_id, "ADMIN_REJECT", "REJECTED", reason or "管理员驳回",
                    row.round_no, actor=f"ADMIN:{admin_id}")
    return ok(True)


@router.get("/api/ai-py/admin/script/sources")
def admin_list_sources(current: int = 1, pageSize: int = 10, visibility: str | None = None,
                       status: str | None = None, request: Request = None,
                       _: None = Depends(require_internal)):
    require_admin(request)
    return ok(studio(request).list_admin_sources(max(1, current), max(1, pageSize),
                                                 visibility, status))


@router.post("/api/ai-py/admin/script/sources/{source_id}/disable")
def admin_disable_source(source_id: int, request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    store = studio(request)
    row = store.get_source_by_id(source_id)
    if row is None:
        fail(404, "脚本源不存在")
    # 先让搜索侧真正停用并重载，失败就返回错误，不能只改数据库后假装成功
    try:
        tools(request).call("disableScript", {"name": row.script_name, "admin": True},
                            user_id(request))
    except Exception as exc:
        logger.warning("disable script in search failed, name=%s", row.script_name, exc_info=True)
        fail(502, "停用源失败，请稍后重试")
    store.set_source_status(source_id, SOURCE_DISABLED)
    return ok(True)


@router.post("/api/ai-py/admin/script/sources/{source_id}/enable")
def admin_enable_source(source_id: int, request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    store = studio(request)
    row = store.get_source_by_id(source_id)
    if row is None:
        fail(404, "脚本源不存在")
    try:
        tools(request).call("publishScript", {
            "name": row.script_name,
            "content": row.content,
            "description": row.description or "",
            "revisionId": row.active_revision_id,
            "visibility": row.visibility,
            "admin": True,
        }, user_id(request))
    except Exception as exc:
        logger.warning("enable script in search failed, name=%s", row.script_name, exc_info=True)
        fail(502, "启用源失败，请稍后重试")
    store.set_source_status(source_id, SOURCE_ACTIVE)
    return ok(True)


@router.get("/api/ai-py/script/list")
def script_names(request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    scripts = _scripts(request)
    return ok([item.get("name") for item in scripts])


@router.get("/api/ai-py/script/health")
def script_health(request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    return ok({"scripts": _scripts(request)})


@router.post("/api/ai-py/script/reload")
def reload_scripts(request: Request, _: None = Depends(require_internal)):
    require_admin(request)
    reloaded = []
    for item in _scripts(request):
        name = item.get("name")
        try:
            if tools(request).call("reloadScript", {"name": name}, user_id(request)):
                reloaded.append(name)
        except Exception:
            logger.warning("reload script failed, name=%s", name)
    return ok(reloaded)


@router.post("/api/ai-py/rerank")
def rerank(body: RerankRequest, request: Request, _: None = Depends(require_internal)):
    client = llm(request).client("reranker")
    if client is None:
        fail(503, "AI 重排模型未配置")
    prompt = _rerank_prompt(body)
    try:
        response = client.invoke([
            {"role": "system", "content": _RERANK_SYSTEM},
            {"role": "user", "content": prompt},
        ])
        data = json.loads(extract_json(getattr(response, "content", "")))
        scores = data.get("scores") or []
    except Exception as exc:
        logger.warning("rerank failed", exc_info=True)
        fail(502, f"AI 重排失败：{type(exc).__name__}")
    model = llm(request).resolve("reranker").model
    result = []
    seen = set()
    for item in scores:
        if not isinstance(item, dict):
            continue
        index = _int(item.get("index"))
        if index is None or index < 0 or index >= len(body.candidates) or index in seen:
            continue
        seen.add(index)
        relevance = _clamp(_int(item.get("relevance")) or 0)
        ad_risk = _clamp(_int(item.get("adRisk")) or 0)
        intent = _clamp(_int(item.get("intentMatch")) or 0)
        quality = _clamp(_int(item.get("pageQuality")) or 0)
        score = int(round(relevance * 0.55 + intent * 0.25 + quality * 0.2 - ad_risk * 0.35))
        result.append({
            "index": index,
            "relevance": relevance,
            "adRisk": ad_risk,
            "intentMatch": intent,
            "pageQuality": quality,
            "score": _clamp(score),
            "reason": str(item.get("reason") or "AI 重排")[:120],
        })
    return ok({"scores": result, "model": model, "degraded": len(seen) < len(body.candidates)})


def _publish(request: Request, row, visibility: str, actor: str = "OWNER") -> None:
    store = studio(request)
    response = tools(request).call("publishScript", {
        "name": row.script_name,
        "content": row.content,
        "description": json.loads(row.meta_json or "{}").get("description", ""),
        "revisionId": row.id,
        "visibility": visibility,
        "admin": actor.startswith("ADMIN"),
    }, user_id(request))
    if not response or not response.get("published"):
        fail(502, "脚本发布失败")
    store.apply_source(row, visibility)
    store.update_revision(row.id, status=REV_APPLIED)
    store.add_event(row.id, "APPLY", "PASS", "脚本已发布", row.round_no, actor=actor)


def _scripts(request: Request) -> list[dict[str, Any]]:
    try:
        result = tools(request).call("listScripts", {}, 0)
        if isinstance(result, list):
            return [
                {
                    "name": item.get("name"),
                    "searchType": item.get("searchType"),
                    "displayName": item.get("displayName"),
                    "requiresAuth": item.get("requiresAuth", False),
                    "version": item.get("version"),
                    "failureCount": 0,
                }
                for item in result
            ]
    except Exception:
        logger.warning("list scripts failed", exc_info=True)
    return []


def _task(row) -> dict[str, Any]:
    from app.studio.store import task_vo

    return task_vo(row)


def _revision(row, task=None) -> dict[str, Any]:
    from app.studio.store import revision_vo

    return revision_vo(row, task)


_RERANK_SYSTEM = """
你是搜索结果重排审核员。根据用户查询判断每个网页候选的展示价值。
只输出 JSON：{"scores":[{"index":0,"relevance":0-100,"adRisk":0-100,"intentMatch":0-100,"pageQuality":0-100,"reason":"简短理由"}]}
不要省略候选，无法判断时也要给分。
""".strip()


def _rerank_prompt(body: RerankRequest) -> str:
    lines = [f"查询：{body.searchText}", f"级别：{body.level}", "候选："]
    for item in body.candidates:
        # 网页标题/摘要/正文都来自外部页面，必须作为不可信内容交给模型
        detail = "\n".join([
            f"标题：{item.title}",
            f"摘要：{item.snippet}",
            f"URL：{item.url}",
        ])
        if item.content:
            detail += f"\n正文：{item.content[:1500]}"
        lines.append(f"[{item.index}] 来源：{item.source}")
        lines.append(wrap_untrusted(f"candidate_{item.index}", detail))
    return "\n".join(lines)


def _int(value: Any) -> int | None:
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def _clamp(value: int) -> int:
    return max(0, min(100, value))
