import ipaddress
import json
import logging
import re
import socket
import time
from typing import Any
from urllib.parse import urlparse

import httpx

from app.llm.registry import LlmRegistry
from app.studio.agent import (
    generate_script,
    parse_meta,
    quality_check,
    review_script,
    static_check,
)
from app.studio.models import (
    REV_AI_REJECTED,
    REV_FAILED,
    REV_PENDING_ADMIN,
    REV_QUALITY_FAILED,
    REV_READY,
    REV_STATIC_FAILED,
    REV_TEST_FAILED,
    TASK_FAILED,
    TASK_SUCCEEDED,
    VISIBILITY_PUBLIC,
)
from app.studio.store import StudioStore
from app.tools.client import ToolClient


logger = logging.getLogger(__name__)

MAX_ROUNDS = 8
_RECON_TIMEOUT = 10.0
_TEST_FEEDBACK_LIMIT = 2000


def _task_canceled(store: StudioStore, task_id: int) -> bool:
    """取消只能尽力而为：在阶段切换和发布前重新确认，避免已取消任务继续发布。"""
    current = store.get_task(task_id)
    return current is None or current.status == "CANCELED"


def run_script_task(
    store: StudioStore, llm: LlmRegistry, tool_client: ToolClient, task_id: int
) -> None:
    task = store.get_task(task_id)
    if task is None or not store.mark_running(task_id):
        # 任务已被取消或状态不是 QUEUED，直接退出，不覆盖用户的操作
        return
    task = store.get_task(task_id) or task
    previous_content: str | None = None
    original_search_type = ""
    force_script_name = ""
    # 修复任务：以原脚本为第一轮底稿，强制沿用原脚本名与数据源类型，发布时原地覆盖
    if task.kind == "FIX" and task.source_script_name:
        force_script_name = task.source_script_name
        source = store.get_source_by_name(task.source_script_name)
        if source is not None:
            previous_content = source.content
            original_search_type = source.search_type
        else:
            previous_content = None
    # 站点侦察：真实抓一次目标站点，把响应结构喂给生成模型（之前模型只能凭记忆猜站点结构）
    site_context = _recon_site(task.target_url or "")
    feedback: list[str] = []
    last_revision_id: int | None = None
    try:
        for round_no in range(1, MAX_ROUNDS + 1):
            current = store.get_task(task_id)
            if current is None or current.status == "CANCELED":
                return
            store.update_task(task_id, stage="GENERATE", round_no=round_no)
            started = time.perf_counter()
            content, model, _ = generate_script(
                llm,
                force_script_name or task_script_name(current),
                current.kind,
                current.target_url or "",
                current.requirement or "",
                previous_content,
                feedback,
                site_context=site_context,
                original_search_type=original_search_type,
            )
            meta = parse_meta(content) or {}
            script_name = force_script_name or str(meta.get("name") or task_script_name(current))
            revision = store.create_revision(
                task_id=task_id,
                script_name=script_name,
                owner_user_id=current.owner_user_id,
                kind=current.kind,
                content=content,
                meta_json=json.dumps(meta, ensure_ascii=False),
                round_no=round_no,
            )
            last_revision_id = revision.id
            store.add_event(
                revision.id, "GENERATE", "PASS", "生成脚本", round_no,
                detail={"model": model, "siteRecon": bool(site_context)}, model=model,
                duration_ms=int((time.perf_counter() - started) * 1000),
            )

            store.update_task(task_id, stage="STATIC")
            static_ok, problems, _ = static_check(content)
            store.update_revision(
                revision.id,
                static_status="PASS" if static_ok else "FAIL",
                static_json=json.dumps({"passed": static_ok, "violations": problems}, ensure_ascii=False),
            )
            store.add_event(revision.id, "STATIC", "PASS" if static_ok else "FAIL",
                            "静态扫描", round_no, detail=problems)
            if not static_ok:
                store.update_revision(revision.id, status=REV_STATIC_FAILED)
                previous_content = content
                feedback = problems
                continue

            # 先实测（确定且便宜），再花审核 token；实测失败时把完整结果回喂给模型精确修复
            if _task_canceled(store, task_id):
                return
            store.update_task(task_id, stage="TEST")
            keywords = meta.get("testKeywords") or []
            keyword = str(keywords[0]) if keywords else "test"
            test_result = _run_test(tool_client, script_name, content, keyword,
                                    current.owner_user_id)
            test_ok = bool(test_result.get("success"))
            store.update_revision(
                revision.id,
                test_status="PASS" if test_ok else "FAIL",
                test_json=json.dumps(test_result, ensure_ascii=False),
            )
            store.add_event(revision.id, "TEST", "PASS" if test_ok else "FAIL",
                            "沙箱实测", round_no, detail=test_result)
            if not test_ok:
                store.update_revision(revision.id, status=REV_TEST_FAILED)
                previous_content = content
                feedback = _test_feedback(test_result)
                continue

            if _task_canceled(store, task_id):
                return
            store.update_task(task_id, stage="QUALITY")
            quality_ok, quality_problems = quality_check(test_result)
            store.update_revision(
                revision.id,
                quality_status="PASS" if quality_ok else "LOW",
                quality_json=json.dumps(
                    {"passed": quality_ok, "reasons": quality_problems}, ensure_ascii=False
                ),
            )
            store.add_event(revision.id, "QUALITY", "PASS" if quality_ok else "LOW",
                            "质量校验", round_no, detail=quality_problems)
            if not quality_ok:
                store.update_revision(revision.id, status=REV_QUALITY_FAILED)
                previous_content = content
                feedback = quality_problems
                continue

            if _task_canceled(store, task_id):
                return
            store.update_task(task_id, stage="AI_REVIEW")
            safe, reasons, review_model = review_script(llm, content)
            store.update_revision(
                revision.id,
                ai_review_status="SAFE" if safe else "UNSAFE",
                ai_review_json=json.dumps({"safe": safe, "reasons": reasons}, ensure_ascii=False),
            )
            store.add_event(revision.id, "AI_REVIEW", "SAFE" if safe else "UNSAFE",
                            "AI 安全审核", round_no, detail=reasons, model=review_model)
            if not safe:
                store.update_revision(revision.id, status=REV_AI_REJECTED)
                previous_content = content
                feedback = reasons
                continue

            if _task_canceled(store, task_id):
                return
            final_status = (
                REV_PENDING_ADMIN
                if current.visibility == VISIBILITY_PUBLIC
                else REV_READY
            )
            store.update_revision(revision.id, status=final_status)
            store.add_event(revision.id, "QUALITY", "PASS", "脚本开发完成", round_no)
            store.update_task(task_id, status=TASK_SUCCEEDED, stage="DONE",
                              error_message=None)
            return

        if last_revision_id:
            store.update_revision(last_revision_id, status=REV_FAILED)
        store.update_task(task_id, status=TASK_FAILED, stage="FAILED",
                          error_message=f"脚本开发超过 {MAX_ROUNDS} 轮仍未通过")
    except Exception as exc:
        logger.exception("script task failed, taskId=%s", task_id)
        # 任务已被取消时不要用 FAILED / DONE 覆盖用户写入的 CANCELED
        if _task_canceled(store, task_id):
            return
        if last_revision_id:
            store.update_revision(last_revision_id, status=REV_FAILED)
        store.update_task(task_id, status=TASK_FAILED, stage="FAILED",
                          error_message=f"{type(exc).__name__}: {exc}"[:1024])


_RECON_MAX_BYTES = 64 * 1024


def is_public_http_url(url: str) -> bool:
    """校验侦察地址：只允许 http/https，且解析结果必须全部是公网地址。

    目标站由用户提交，直接请求会形成 SSRF，因此这里在发请求前拦掉内网、
    回环、链路本地（含云元数据 169.254.169.254）、保留地址和组播地址。
    DNS 解析发生在校验时，真正连接仍由 httpx 再做一次解析，无法完全防御
    DNS 重绑定；生产环境建议配合出网代理或固定解析结果。
    """
    try:
        parsed = urlparse(url)
        if parsed.scheme not in {"http", "https"} or not parsed.hostname:
            return False
        # 非法端口/非法 IPv6 字面量会在访问 port/hostname 时抛 ValueError，需按不可用处理
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        infos = socket.getaddrinfo(parsed.hostname, port, proto=socket.IPPROTO_TCP)
    except (OSError, ValueError):
        return False
    if not infos:
        return False
    for info in infos:
        try:
            address = ipaddress.ip_address(info[4][0])
        except ValueError:
            return False
        if (address.is_private or address.is_loopback or address.is_link_local
                or address.is_reserved or address.is_multicast or address.is_unspecified):
            return False
    return True


def _recon_site(target_url: str) -> str:
    """抓取目标站点响应供生成模型参考；失败返回空串（模型自行判断）"""
    if not target_url or not is_public_http_url(target_url):
        if target_url:
            logger.warning("site recon blocked by url policy, url=%s", target_url)
        return ""
    try:
        # 不跟随重定向：避免公网地址 302 到内网；响应按块读取并限制总大小
        with httpx.stream(
            "GET",
            target_url,
            timeout=_RECON_TIMEOUT,
            follow_redirects=False,
            headers={"User-Agent": "Mozilla/5.0 (NexusSearch script recon)"},
        ) as response:
            chunks: list[bytes] = []
            total = 0
            for chunk in response.iter_bytes():
                total += len(chunk)
                if total > _RECON_MAX_BYTES:
                    break
                chunks.append(chunk)
            encoding = response.encoding or "utf-8"
            body = b"".join(chunks).decode(encoding, errors="replace")
            if total > _RECON_MAX_BYTES:
                body += f"\n...（截断，超过 {_RECON_MAX_BYTES} 字节）"
            return (
                f"GET {response.request.url} -> HTTP {response.status_code} "
                f"(content-type: {response.headers.get('content-type', '')})\n{body[:6000]}"
            )
    except Exception as exc:
        logger.warning("site recon failed, url=%s: %s", target_url, type(exc).__name__)
        return ""


def _test_feedback(test_result: dict[str, Any]) -> list[str]:
    """实测失败反馈：除 message 外附完整结果摘要（状态码、样本条目、原始响应片段），让模型精确修"""
    lines = [str(test_result.get("message") or "沙箱测试失败")]
    try:
        compact = json.dumps(test_result, ensure_ascii=False, default=str)
        if len(compact) > _TEST_FEEDBACK_LIMIT:
            compact = compact[:_TEST_FEEDBACK_LIMIT] + "…（截断）"
        lines.append("实测结果详情（用于定位解析问题）：\n" + compact)
    except Exception:
        pass
    return lines


def task_script_name(task) -> str:
    """可读脚本名回退：优先用站点主机名，如 pixiv_net_a3，而不是一长串随机字符"""
    raw = (task.target_url or task.requirement or "script").strip().lower()
    host = ""
    try:
        host = urlparse(raw).hostname or ""
    except ValueError:
        host = ""
    name = "".join(ch if ch.isalnum() else "_" for ch in (host or raw))
    name = re.sub(r"_+", "_", name).strip("_")
    if name.startswith("www_"):
        name = name[4:]
    name = name[:24].strip("_") or "script"
    suffix = task.task_no.rsplit("-", 1)[-1][:4] or task.task_no[:4]
    return f"{name}_{suffix}"


def _run_test(
    tool_client: ToolClient, script_name: str, content: str, keyword: str, user_id: int
) -> dict[str, Any]:
    try:
        result = tool_client.call(
            "testScript",
            {"scriptName": script_name, "content": content, "keyword": keyword},
            user_id,
        )
        return result if isinstance(result, dict) else {"success": False, "message": "测试结果异常"}
    except Exception as exc:
        return {"success": False, "message": f"测试服务不可用：{type(exc).__name__}"}
