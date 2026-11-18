import hashlib
import json
import re
import secrets
from datetime import datetime
from typing import Any
from urllib.parse import urlparse

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.studio.models import (
    REV_SUPERSEDED,
    SOURCE_ACTIVE,
    SOURCE_DISABLED,
    VISIBILITY_PRIVATE,
    ScriptDevTaskRow,
    ScriptRevisionEventRow,
    ScriptRevisionRow,
    ScriptSourceRow,
)


class StudioStore:
    def __init__(self, engine) -> None:
        self.engine = engine

    def create_task(
        self, owner_user_id: int, kind: str, target_url: str, requirement: str, visibility: str,
        source_script_name: str = "",
    ) -> ScriptDevTaskRow:
        with Session(self.engine, expire_on_commit=False) as session:
            row = ScriptDevTaskRow(
                task_no=self._new_task_no(session, target_url),
                owner_user_id=owner_user_id,
                kind=kind,
                source_script_name=(source_script_name or "").strip() or None,
                target_url=target_url,
                requirement=requirement,
                visibility=visibility,
                status="QUEUED",
                stage="QUEUED",
                round_no=0,
            )
            session.add(row)
            session.commit()
            session.refresh(row)
            return row

    def get_source_by_name(self, script_name: str) -> ScriptSourceRow | None:
        if not script_name:
            return None
        with Session(self.engine) as session:
            return session.execute(
                select(ScriptSourceRow).where(ScriptSourceRow.script_name == script_name)
            ).scalar_one_or_none()

    def _new_task_no(self, session: Session, target_url: str) -> str:
        """可读任务号：站点名-月日-短随机，如 pixiv-1117-a3。冲突时重试。"""
        host = ""
        try:
            host = urlparse((target_url or "").strip()).hostname or ""
        except ValueError:
            host = ""
        slug = re.sub(r"[^a-z0-9]+", "-", host.lower()).strip("-")
        if slug.startswith("www-"):
            slug = slug[4:]
        slug = (slug[:16].strip("-") or "task")
        for _ in range(5):
            candidate = f"{slug}-{datetime.now():%m%d}-{secrets.token_hex(2)}"
            exists = session.execute(
                select(func.count()).select_from(ScriptDevTaskRow).where(
                    ScriptDevTaskRow.task_no == candidate
                )
            ).scalar_one()
            if not exists:
                return candidate
        return f"{slug}-{datetime.now():%m%d%H%M%S}-{secrets.token_hex(3)}"

    def get_task(self, task_id: int) -> ScriptDevTaskRow | None:
        with Session(self.engine) as session:
            return session.get(ScriptDevTaskRow, task_id)

    def get_task_by_no(self, task_no: str) -> ScriptDevTaskRow | None:
        with Session(self.engine) as session:
            return session.execute(
                select(ScriptDevTaskRow).where(ScriptDevTaskRow.task_no == task_no)
            ).scalar_one_or_none()

    def list_tasks(self, owner_user_id: int, current: int, page_size: int) -> dict[str, Any]:
        with Session(self.engine) as session:
            total = session.execute(
                select(func.count()).select_from(ScriptDevTaskRow).where(
                    ScriptDevTaskRow.owner_user_id == owner_user_id
                )
            ).scalar_one()
            rows = session.execute(
                select(ScriptDevTaskRow)
                .where(ScriptDevTaskRow.owner_user_id == owner_user_id)
                .order_by(ScriptDevTaskRow.id.desc())
                .limit(page_size)
                .offset((current - 1) * page_size)
            ).scalars().all()
        return {"records": [task_vo(row) for row in rows], "total": total,
                "current": current, "pageSize": page_size}

    def update_task(self, task_id: int, **values: Any) -> None:
        with Session(self.engine) as session:
            session.execute(
                ScriptDevTaskRow.__table__.update()
                .where(ScriptDevTaskRow.id == task_id)
                .values(**values)
            )
            session.commit()

    def mark_running(self, task_id: int) -> bool:
        """仅允许 QUEUED 转 RUNNING，避免覆盖用户刚写入的 CANCELED。"""
        with Session(self.engine) as session:
            result = session.execute(
                ScriptDevTaskRow.__table__.update()
                .where(
                    ScriptDevTaskRow.id == task_id,
                    ScriptDevTaskRow.status == "QUEUED",
                )
                .values(status="RUNNING", stage="RECON")
            )
            session.commit()
            return result.rowcount > 0

    def count_active_tasks(self, owner_user_id: int) -> int:
        with Session(self.engine) as session:
            return session.execute(
                select(func.count()).select_from(ScriptDevTaskRow).where(
                    ScriptDevTaskRow.owner_user_id == owner_user_id,
                    ScriptDevTaskRow.status.in_(["QUEUED", "RUNNING"]),
                )
            ).scalar_one()

    def create_revision(
        self,
        task_id: int,
        script_name: str,
        owner_user_id: int,
        kind: str,
        content: str,
        meta_json: str,
        round_no: int,
    ) -> ScriptRevisionRow:
        with Session(self.engine, expire_on_commit=False) as session:
            session.execute(
                ScriptRevisionRow.__table__.update()
                .where(ScriptRevisionRow.task_id == task_id)
                .values(status=REV_SUPERSEDED)
            )
            row = ScriptRevisionRow(
                task_id=task_id,
                script_name=script_name,
                owner_user_id=owner_user_id,
                kind=kind,
                content=content,
                meta_json=meta_json,
                round_no=round_no,
                status="DRAFT",
            )
            session.add(row)
            session.commit()
            session.refresh(row)
            return row

    def get_revision(self, revision_id: int) -> ScriptRevisionRow | None:
        with Session(self.engine) as session:
            return session.get(ScriptRevisionRow, revision_id)

    def list_revisions(
        self, owner_user_id: int, current: int, page_size: int
    ) -> dict[str, Any]:
        with Session(self.engine) as session:
            total = session.execute(
                select(func.count()).select_from(ScriptRevisionRow).where(
                    ScriptRevisionRow.owner_user_id == owner_user_id
                )
            ).scalar_one()
            rows = session.execute(
                select(ScriptRevisionRow)
                .where(ScriptRevisionRow.owner_user_id == owner_user_id)
                .order_by(ScriptRevisionRow.id.desc())
                .limit(page_size)
                .offset((current - 1) * page_size)
            ).scalars().all()
            tasks = _task_map(session, rows)
        return {"records": [revision_vo(row, tasks.get(row.task_id)) for row in rows],
                "total": total, "current": current, "pageSize": page_size}

    def list_admin_revisions(
        self, current: int, page_size: int, status: str | None
    ) -> dict[str, Any]:
        query = select(ScriptRevisionRow)
        count = select(func.count()).select_from(ScriptRevisionRow)
        if status:
            query = query.where(ScriptRevisionRow.status == status)
            count = count.where(ScriptRevisionRow.status == status)
        with Session(self.engine) as session:
            total = session.execute(count).scalar_one()
            rows = session.execute(
                query.order_by(ScriptRevisionRow.id.desc())
                .limit(page_size)
                .offset((current - 1) * page_size)
            ).scalars().all()
            tasks = _task_map(session, rows)
        return {"records": [revision_vo(row, tasks.get(row.task_id)) for row in rows],
                "total": total, "current": current, "pageSize": page_size}

    def update_revision(self, revision_id: int, **values: Any) -> None:
        with Session(self.engine) as session:
            session.execute(
                ScriptRevisionRow.__table__.update()
                .where(ScriptRevisionRow.id == revision_id)
                .values(**values)
            )
            session.commit()

    def delete_revision(self, revision_id: int) -> None:
        with Session(self.engine) as session:
            session.execute(
                ScriptRevisionEventRow.__table__.delete().where(
                    ScriptRevisionEventRow.revision_id == revision_id
                )
            )
            session.execute(
                ScriptRevisionRow.__table__.delete().where(
                    ScriptRevisionRow.id == revision_id
                )
            )
            session.commit()

    def add_event(
        self,
        revision_id: int,
        event_type: str,
        status: str | None,
        summary: str,
        round_no: int | None = None,
        actor: str | None = "SYSTEM",
        detail: Any = None,
        model: str | None = None,
        duration_ms: int | None = None,
    ) -> None:
        with Session(self.engine) as session:
            session.add(
                ScriptRevisionEventRow(
                    revision_id=revision_id,
                    round_no=round_no,
                    event_type=event_type,
                    actor=actor,
                    status=status,
                    summary=summary,
                    detail_json=json.dumps(detail, ensure_ascii=False)
                    if detail is not None
                    else None,
                    model=model,
                    duration_ms=duration_ms,
                )
            )
            session.commit()

    def list_events(self, revision_id: int) -> list[dict[str, Any]]:
        with Session(self.engine) as session:
            rows = session.execute(
                select(ScriptRevisionEventRow)
                .where(ScriptRevisionEventRow.revision_id == revision_id)
                .order_by(ScriptRevisionEventRow.id.asc())
            ).scalars().all()
        return [event_vo(row) for row in rows]

    def list_sources(self, owner_user_id: int) -> list[dict[str, Any]]:
        """只列出该用户自己的脚本源（含已停用）；公开源不属于“我的源”。"""
        with Session(self.engine) as session:
            query = select(ScriptSourceRow).where(
                ScriptSourceRow.owner_user_id == owner_user_id
            )
            rows = session.execute(query.order_by(ScriptSourceRow.id.desc())).scalars().all()
        return [source_vo(row) for row in rows]

    def list_admin_sources(
        self, current: int, page_size: int, visibility: str | None, status: str | None
    ) -> dict[str, Any]:
        query = select(ScriptSourceRow)
        count = select(func.count()).select_from(ScriptSourceRow)
        if visibility:
            query = query.where(ScriptSourceRow.visibility == visibility)
            count = count.where(ScriptSourceRow.visibility == visibility)
        if status:
            query = query.where(ScriptSourceRow.status == status)
            count = count.where(ScriptSourceRow.status == status)
        with Session(self.engine) as session:
            total = session.execute(count).scalar_one()
            rows = session.execute(
                query.order_by(ScriptSourceRow.id.desc())
                .limit(page_size)
                .offset((current - 1) * page_size)
            ).scalars().all()
        return {"records": [source_vo(row) for row in rows], "total": total,
                "current": current, "pageSize": page_size}

    def apply_source(self, revision: ScriptRevisionRow, visibility: str) -> ScriptSourceRow:
        meta = json.loads(revision.meta_json or "{}")
        with Session(self.engine, expire_on_commit=False) as session:
            row = session.execute(
                select(ScriptSourceRow).where(
                    ScriptSourceRow.script_name == revision.script_name
                )
            ).scalar_one_or_none()
            values = {
                "search_type": meta.get("searchType", ""),
                "display_name": meta.get("displayName", revision.script_name),
                "description": meta.get("description", ""),
                "owner_user_id": revision.owner_user_id,
                "visibility": visibility,
                "status": SOURCE_ACTIVE,
                "active_revision_id": revision.id,
                "content": revision.content,
                "checksum": hashlib.sha256(revision.content.encode("utf-8")).hexdigest(),
                "requires_auth": bool(meta.get("requiresAuth", False)),
                "allowed_hosts": json.dumps(meta.get("allowedHosts", []), ensure_ascii=False),
                "filters": json.dumps(meta.get("filters", []), ensure_ascii=False),
            }
            if row is None:
                row = ScriptSourceRow(
                    script_name=revision.script_name,
                    source_url=meta.get("sourceUrl"),
                    **values,
                )
                session.add(row)
            else:
                session.execute(
                    ScriptSourceRow.__table__.update()
                    .where(ScriptSourceRow.id == row.id)
                    .values(**values)
                )
                row = session.get(ScriptSourceRow, row.id)
            session.commit()
            session.refresh(row)
            return row

    def set_source_status(self, source_id: int, status: str) -> ScriptSourceRow | None:
        with Session(self.engine, expire_on_commit=False) as session:
            row = session.get(ScriptSourceRow, source_id)
            if row is None:
                return None
            session.execute(
                ScriptSourceRow.__table__.update()
                .where(ScriptSourceRow.id == source_id)
                .values(status=status)
            )
            session.commit()
            return session.get(ScriptSourceRow, source_id)

    def get_source_by_id(self, source_id: int) -> ScriptSourceRow | None:
        with Session(self.engine) as session:
            return session.get(ScriptSourceRow, source_id)

    def source_by_name(self, name: str) -> ScriptSourceRow | None:
        with Session(self.engine) as session:
            return session.execute(
                select(ScriptSourceRow).where(ScriptSourceRow.script_name == name)
            ).scalar_one_or_none()


def task_vo(row: ScriptDevTaskRow) -> dict[str, Any]:
    return {
        "id": row.id,
        "taskNo": row.task_no,
        "kind": row.kind,
        "targetUrl": row.target_url,
        "visibility": row.visibility,
        "status": row.status,
        "stage": row.stage,
        "roundNo": row.round_no,
        "errorMessage": row.error_message,
        "createTime": row.create_time.isoformat() if row.create_time else None,
        "updateTime": row.update_time.isoformat() if row.update_time else None,
    }


def _task_map(session: Session, rows: list[ScriptRevisionRow]) -> dict[int, ScriptDevTaskRow]:
    task_ids = {row.task_id for row in rows if row.task_id}
    if not task_ids:
        return {}
    tasks = session.execute(
        select(ScriptDevTaskRow).where(ScriptDevTaskRow.id.in_(task_ids))
    ).scalars().all()
    return {task.id: task for task in tasks}


def revision_vo(row: ScriptRevisionRow, task: ScriptDevTaskRow | None = None) -> dict[str, Any]:
    meta: dict[str, Any] = {}
    if row.meta_json:
        try:
            parsed = json.loads(row.meta_json)
            if isinstance(parsed, dict):
                meta = parsed
        except json.JSONDecodeError:
            meta = {}
    return {
        "id": row.id,
        "taskId": row.task_id,
        "taskNo": task.task_no if task else None,
        "targetUrl": task.target_url if task else None,
        "scriptName": row.script_name,
        "displayName": meta.get("displayName") or row.script_name,
        "kind": row.kind,
        "roundNo": row.round_no,
        "status": row.status,
        "content": row.content,
        "metaJson": row.meta_json,
        "staticStatus": row.static_status,
        "staticReport": row.static_json,
        "aiReviewStatus": row.ai_review_status,
        "aiReviewReport": row.ai_review_json,
        "testStatus": row.test_status,
        "testReport": row.test_json,
        "qualityStatus": row.quality_status,
        "qualityReport": row.quality_json,
        "createTime": row.create_time.isoformat() if row.create_time else None,
    }


def source_vo(row: ScriptSourceRow) -> dict[str, Any]:
    meta: dict[str, Any] = {}
    match = re.search(r"/\*\s*nexus-script\s*(\{.*?})\s*\*/", row.content or "", re.S)
    if match:
        try:
            parsed = json.loads(match.group(1))
            if isinstance(parsed, dict):
                meta = parsed
        except json.JSONDecodeError:
            meta = {}
    return {
        "id": row.id,
        "scriptName": row.script_name,
        "searchType": row.search_type,
        "displayName": row.display_name,
        "description": row.description,
        "sourceUrl": row.source_url,
        "ownerUserId": row.owner_user_id,
        "visibility": row.visibility,
        "status": row.status,
        "activeRevisionId": row.active_revision_id,
        "checksum": row.checksum,
        "requiresAuth": row.requires_auth,
        "imageProxy": bool(meta.get("imageProxy", False)),
        "imageProxyHosts": meta.get("imageProxyHosts", []),
        "failureCount": 0,
        "lastReloadTime": None,
        "createTime": row.create_time.isoformat() if row.create_time else None,
    }


def event_vo(row: ScriptRevisionEventRow) -> dict[str, Any]:
    return {
        "id": row.id,
        "roundNo": row.round_no,
        "eventType": row.event_type,
        "actor": row.actor,
        "status": row.status,
        "summary": row.summary,
        "model": row.model,
        "durationMs": row.duration_ms,
        "createTime": row.create_time.isoformat() if row.create_time else None,
    }
