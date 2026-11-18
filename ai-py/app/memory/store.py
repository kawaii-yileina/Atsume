import json
import logging
import threading
from dataclasses import dataclass, field
from datetime import datetime
from typing import Any

from sqlalchemy import BigInteger, DateTime, Integer, String, Text, create_engine, delete, select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import DeclarativeBase, Mapped, Session, mapped_column, sessionmaker

from app.config import Settings

logger = logging.getLogger(__name__)


class Base(DeclarativeBase):
    pass


class SessionRow(Base):
    __tablename__ = "chat_session"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    session_key: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    user_id: Mapped[int | None] = mapped_column(BigInteger, index=True, nullable=True)
    title: Mapped[str | None] = mapped_column(String(128), nullable=True)
    memory_state: Mapped[str | None] = mapped_column(Text, nullable=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)
    update_time: Mapped[datetime] = mapped_column(
        DateTime, default=datetime.now, onupdate=datetime.now
    )
    is_delete: Mapped[int] = mapped_column(Integer, default=0)


class MessageRow(Base):
    __tablename__ = "chat_message"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    session_key: Mapped[str] = mapped_column(String(64), index=True)
    role: Mapped[str] = mapped_column(String(16))
    content: Mapped[str] = mapped_column(Text)
    blocks: Mapped[str | None] = mapped_column(Text, nullable=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)


@dataclass
class Message:
    role: str
    content: str
    result_blocks: list[dict[str, Any]] = field(default_factory=list)
    create_time: datetime = field(default_factory=lambda: datetime.now())


@dataclass
class SessionInfo:
    session_key: str
    user_id: int
    title: str
    update_time: datetime


class MemoryStore:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._sessions: dict[str, SessionInfo] = {}
        self._messages: dict[str, list[Message]] = {}

    def ensure_session(self, session_key: str, user_id: int) -> int:
        with self._lock:
            existing = self._sessions.get(session_key)
            if existing is None:
                existing = SessionInfo(session_key, user_id, "", datetime.now())
                self._sessions[session_key] = existing
            elif existing.user_id == 0 and user_id > 0:
                existing.user_id = user_id
            return existing.user_id

    def session_owner(self, session_key: str) -> int | None:
        with self._lock:
            existing = self._sessions.get(session_key)
            return None if existing is None else existing.user_id

    def append_message(
        self,
        session_key: str,
        role: str,
        content: str,
        result_blocks: list[dict[str, Any]] | None = None,
    ) -> None:
        with self._lock:
            self._messages.setdefault(session_key, []).append(
                Message(role, content, result_blocks or [])
            )
            if session_key in self._sessions:
                info = self._sessions[session_key]
                info.update_time = datetime.now()

    def list_messages(self, session_key: str, limit: int = 50) -> list[Message]:
        with self._lock:
            return list(self._messages.get(session_key, []))[-limit:]

    def list_sessions(self, user_id: int) -> list[SessionInfo]:
        with self._lock:
            return [s for s in self._sessions.values() if s.user_id == user_id]

    def delete_session(self, session_key: str, user_id: int) -> bool:
        with self._lock:
            session = self._sessions.get(session_key)
            if session is None or session.user_id != user_id:
                return False
            self._sessions.pop(session_key, None)
            self._messages.pop(session_key, None)
            return True

    def record_tool_call(self, *args: Any, **kwargs: Any) -> None:
        logger.debug("tool call recorded in memory store: %s", kwargs.get("tool"))


class SqlStore:
    def __init__(self, database_url: str) -> None:
        self.engine = create_engine(database_url, pool_pre_ping=True, pool_recycle=1800)
        self.session_factory = sessionmaker(bind=self.engine, expire_on_commit=False)
        Base.metadata.create_all(self.engine)

    def ensure_session(self, session_key: str, user_id: int) -> int:
        with self.session_factory() as session:
            # 不复用已删除会话的记忆，同一个 key 再次使用视为全新会话
            row = session.scalar(
                select(SessionRow).where(SessionRow.session_key == session_key)
            )
            if row is None:
                row = SessionRow(
                    session_key=session_key,
                    user_id=user_id if user_id > 0 else None,
                    memory_state="[]",
                )
                session.add(row)
                try:
                    session.commit()
                except IntegrityError:
                    # 并发首次创建：另一个请求已插入，回滚后按已存在会话继续
                    session.rollback()
                    row = session.scalar(
                        select(SessionRow).where(SessionRow.session_key == session_key)
                    )
                    if row is None:
                        raise
                    return self._adopt_session(session, row, user_id)
            elif row.is_delete:
                session.execute(
                    delete(MessageRow).where(MessageRow.session_key == session_key)
                )
                row.is_delete = 0
                row.memory_state = "[]"
                row.title = None
                row.update_time = datetime.now()
                if user_id > 0:
                    row.user_id = user_id
                session.commit()
            elif (row.user_id is None or row.user_id == 0) and user_id > 0:
                row.user_id = user_id
                row.update_time = datetime.now()
                session.commit()
            return int(row.user_id or 0)

    def _adopt_session(self, session: Session, row: SessionRow, user_id: int) -> int:
        """并发插入冲突后的收尾：复用已存在会话，必要时补齐匿名会话的归属。"""
        if row.is_delete:
            session.execute(
                delete(MessageRow).where(MessageRow.session_key == row.session_key)
            )
            row.is_delete = 0
            row.memory_state = "[]"
            row.title = None
        if (row.user_id is None or row.user_id == 0) and user_id > 0:
            row.user_id = user_id
        row.update_time = datetime.now()
        session.commit()
        return int(row.user_id or 0)

    def session_owner(self, session_key: str) -> int | None:
        with self.session_factory() as session:
            row = session.scalar(
                select(SessionRow).where(
                    SessionRow.session_key == session_key, SessionRow.is_delete == 0
                )
            )
            return None if row is None else int(row.user_id or 0)

    def append_message(
        self,
        session_key: str,
        role: str,
        content: str,
        result_blocks: list[dict[str, Any]] | None = None,
    ) -> None:
        with self.session_factory() as session:
            session.add(
                MessageRow(
                    session_key=session_key,
                    role="ai" if role == "assistant" else role,
                    content=content[:60000],
                    blocks=json.dumps(result_blocks, ensure_ascii=False)
                    if result_blocks
                    else None,
                )
            )
            self._touch(session, session_key, content if role == "user" else None)
            session.commit()

    def list_messages(self, session_key: str, limit: int = 50) -> list[Message]:
        with self.session_factory() as session:
            rows = session.scalars(
                select(MessageRow)
                .where(MessageRow.session_key == session_key)
                .order_by(MessageRow.id.desc())
                .limit(limit)
            ).all()
        return [
            Message(
                role="assistant" if row.role == "ai" else row.role,
                content=row.content,
                result_blocks=json.loads(row.blocks) if row.blocks else [],
                create_time=row.create_time,
            )
            for row in reversed(rows)
        ]

    def list_sessions(self, user_id: int) -> list[SessionInfo]:
        with self.session_factory() as session:
            rows = session.scalars(
                select(SessionRow)
                .where(SessionRow.user_id == user_id, SessionRow.is_delete == 0)
                .order_by(SessionRow.update_time.desc())
                .limit(50)
            ).all()
        return [
            SessionInfo(row.session_key, int(row.user_id or 0), row.title or "", row.update_time)
            for row in rows
        ]

    def delete_session(self, session_key: str, user_id: int) -> bool:
        with self.session_factory() as session:
            row = session.scalar(
                select(SessionRow).where(
                    SessionRow.session_key == session_key,
                    SessionRow.user_id == user_id,
                    SessionRow.is_delete == 0,
                )
            )
            if row is None:
                return False
            # 软删会话的同时物理删除消息，确保删除后不能再读到历史
            session.execute(
                delete(MessageRow).where(MessageRow.session_key == session_key)
            )
            row.is_delete = 1
            session.commit()
            return True

    def record_tool_call(
        self,
        session_key: str,
        user_id: int,
        tool: str,
        payload: dict[str, Any],
        result: Any,
        success: bool,
        trace_id: str,
    ) -> None:
        logger.debug(
            "tool call session=%s user=%s tool=%s success=%s trace=%s",
            session_key,
            user_id,
            tool,
            success,
            trace_id,
        )

    def _touch(self, session: Session, session_key: str, title_hint: str | None = None) -> None:
        row = session.scalar(
            select(SessionRow).where(
                SessionRow.session_key == session_key, SessionRow.is_delete == 0
            )
        )
        if row is None:
            return
        row.update_time = datetime.now()
        if title_hint and not row.title:
            row.title = title_hint[:64]


def build_store(settings: Settings):
    if not settings.database_enabled:
        logger.warning("AI_PY_DATABASE_ENABLED=false, using in-memory store")
        return MemoryStore()
    try:
        return SqlStore(settings.database_url)
    except Exception:
        logger.exception("connect nexus_ai failed, refuse to start with memory store")
        raise

