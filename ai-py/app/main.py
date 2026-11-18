import json
import logging
from concurrent.futures import ThreadPoolExecutor
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, Header, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse, StreamingResponse
from pydantic import BaseModel, Field
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.agent.agent import PythonAgent
from app.config import get_settings
from app.llm.registry import LlmRegistry
from app.memory.store import build_store
from app.observability import TraceMiddleware, configure_logging, current_user_id
from app.sse import format_sse
from app.studio.models import create_tables
from app.studio.router import router as studio_router
from app.studio.store import StudioStore
from app.tools.client import ToolClient

settings = get_settings()
configure_logging(settings.log_level, settings.app_name)
logger = logging.getLogger(__name__)

store = build_store(settings)
tool_client = ToolClient(settings)
engine = getattr(store, "engine", None)
if engine is not None:
    create_tables(engine)
llm_registry = LlmRegistry(settings, engine)
studio_store = StudioStore(engine) if engine is not None else None
executor = ThreadPoolExecutor(max_workers=2, thread_name_prefix="script-dev")
agent = PythonAgent(settings, tool_client, store, llm_registry, studio_store, executor)


@asynccontextmanager
async def lifespan(_: FastAPI):
    logger.info("nexus-ai-py started, java=%s", settings.java_base_url)
    yield
    executor.shutdown(wait=False, cancel_futures=True)
    logger.info("nexus-ai-py stopped")


app = FastAPI(title=settings.app_name, lifespan=lifespan)
app.add_middleware(TraceMiddleware)
app.state.llm_registry = llm_registry
app.state.studio_store = studio_store
app.state.tool_client = tool_client
app.state.executor = executor
app.include_router(studio_router)


class ChatRequest(BaseModel):
    sessionId: str = Field(min_length=1, max_length=128)
    message: str = Field(min_length=1, max_length=500)


def require_internal(x_internal_token: str | None = Header(default=None)) -> None:
    if settings.internal_token and x_internal_token != settings.internal_token:
        raise HTTPException(status_code=401, detail="internal token invalid")


def ensure_owned(session_key: str, user_id: int) -> None:
    owner = store.ensure_session(session_key, user_id)
    if owner not in (0, user_id):
        raise HTTPException(status_code=403, detail="session belongs to another user")

def ok(data: Any) -> dict[str, Any]:
    return {"code": 0, "data": data, "message": "ok"}


@app.get("/healthz")
async def healthz() -> dict[str, str]:
    return {"status": "UP", "engine": "python"}


@app.get("/api/agent/sessions")
async def list_sessions(
    request: Request, _: None = Depends(require_internal)
) -> dict[str, Any]:
    user_id = current_user_id(request)
    if user_id <= 0:
        raise HTTPException(status_code=401, detail="login required")
    sessions = store.list_sessions(user_id)
    return ok(
        [
            {
                "sessionKey": item.session_key,
                "title": item.title,
                "updateTime": item.update_time.isoformat(),
            }
            for item in sessions
        ]
    )


@app.get("/api/agent/session/{session_key}/messages")
async def list_messages(
    session_key: str, request: Request, _: None = Depends(require_internal)
) -> dict[str, Any]:
    user_id = current_user_id(request)
    owner = store.session_owner(session_key)
    # owner 为 None 表示会话不存在或已删除，不能再返回空列表冒充成功
    if owner is None:
        raise HTTPException(status_code=404, detail="session not found")
    if owner != 0 and owner != user_id:
        raise HTTPException(status_code=403, detail="session belongs to another user")
    messages = store.list_messages(session_key)
    return ok(
        [
            {
                "role": "ai" if item.role == "assistant" else "user",
                "content": item.content,
                "blocks": json.dumps(item.result_blocks, ensure_ascii=False)
                if item.result_blocks
                else None,
                "createTime": item.create_time.isoformat(),
            }
            for item in messages
        ]
    )


@app.delete("/api/agent/session/{session_key}")
async def delete_session(
    session_key: str, request: Request, _: None = Depends(require_internal)
) -> dict[str, Any]:
    user_id = current_user_id(request)
    if user_id <= 0:
        raise HTTPException(status_code=401, detail="login required")
    return ok(store.delete_session(session_key, user_id))


@app.post("/api/agent/chat/stream")
async def chat_stream(
    body: ChatRequest, request: Request, _: None = Depends(require_internal)
):
    user_id = current_user_id(request)
    trace_id = getattr(request.state, "trace_id", "")
    ensure_owned(body.sessionId, user_id)
    history = store.list_messages(body.sessionId)
    store.append_message(body.sessionId, "user", body.message)

    async def generator():
        assistant_reply = ""
        async for item in agent.stream(
            body.sessionId, user_id, body.message, history, trace_id
        ):
            if item["event"] == "done":
                data = item["data"]
                assistant_reply = data.get("reply", "")
                store.append_message(
                    body.sessionId, "assistant", assistant_reply, data.get("resultBlocks")
                )
                yield format_sse("done", data)
            elif item["event"] == "error":
                yield format_sse("error", item["data"])
            else:
                yield format_sse(item["event"], item["data"])
        if not assistant_reply:
            store.append_message(body.sessionId, "assistant", "")

    return StreamingResponse(
        generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "X-Accel-Buffering": "no",
            "Connection": "keep-alive",
        },
    )


@app.post("/api/agent/chat")
async def chat(body: ChatRequest, request: Request, _: None = Depends(require_internal)):
    user_id = current_user_id(request)
    trace_id = getattr(request.state, "trace_id", "")
    ensure_owned(body.sessionId, user_id)
    history = store.list_messages(body.sessionId)
    store.append_message(body.sessionId, "user", body.message)

    final: dict[str, Any] = {"mode": "fallback", "reply": "", "resultBlocks": []}
    async for item in agent.stream(body.sessionId, user_id, body.message, history, trace_id):
        if item["event"] == "done":
            final = item["data"]
    store.append_message(body.sessionId, "assistant", final.get("reply", ""), final.get("resultBlocks"))
    return ok(final)


@app.exception_handler(StarletteHTTPException)
async def http_exception(_: Request, exc: StarletteHTTPException) -> JSONResponse:
    # 与 Java 侧 BaseResponse 对齐，前端才能拿到真实错误原因
    return JSONResponse(
        status_code=exc.status_code,
        content={"code": exc.status_code, "data": None, "message": str(exc.detail)},
    )


@app.exception_handler(RequestValidationError)
async def validation_exception(_: Request, exc: RequestValidationError) -> JSONResponse:
    return JSONResponse(
        status_code=422,
        content={"code": 422, "data": None, "message": f"参数校验失败：{exc.errors()}"},
    )


@app.exception_handler(Exception)
async def unhandled_exception(_: Request, exc: Exception) -> JSONResponse:
    logger.exception("unhandled ai-py error")
    return JSONResponse(
        status_code=500,
        content={"code": 50000, "data": None, "message": "服务异常，请稍后重试"},
    )
