from datetime import datetime

from sqlalchemy import BigInteger, Boolean, DateTime, Integer, String, Text
from sqlalchemy.orm import Mapped, mapped_column

from app.memory.store import Base


TASK_QUEUED = "QUEUED"
TASK_RUNNING = "RUNNING"
TASK_SUCCEEDED = "SUCCEEDED"
TASK_FAILED = "FAILED"
TASK_CANCELED = "CANCELED"

REV_DRAFT = "DRAFT"
REV_STATIC_FAILED = "STATIC_FAILED"
REV_AI_REJECTED = "AI_REJECTED"
REV_TEST_FAILED = "TEST_FAILED"
REV_QUALITY_FAILED = "QUALITY_FAILED"
REV_READY = "READY_TO_APPLY"
REV_PENDING_ADMIN = "PENDING_ADMIN"
REV_APPLIED = "APPLIED"
REV_REJECTED = "REJECTED"
REV_FAILED = "FAILED"
REV_SUPERSEDED = "SUPERSEDED"

VISIBILITY_PRIVATE = "PRIVATE"
VISIBILITY_PUBLIC = "PUBLIC"
SOURCE_ACTIVE = "ACTIVE"
SOURCE_DISABLED = "DISABLED"


class ScriptDevTaskRow(Base):
    __tablename__ = "script_dev_task"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    task_no: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    owner_user_id: Mapped[int] = mapped_column(BigInteger, index=True)
    kind: Mapped[str] = mapped_column(String(16))
    source_script_name: Mapped[str | None] = mapped_column(String(64), nullable=True)
    target_url: Mapped[str | None] = mapped_column(String(1024), nullable=True)
    requirement: Mapped[str | None] = mapped_column(Text, nullable=True)
    visibility: Mapped[str] = mapped_column(String(16), default=VISIBILITY_PRIVATE)
    status: Mapped[str] = mapped_column(String(16), default=TASK_QUEUED)
    stage: Mapped[str | None] = mapped_column(String(32), nullable=True)
    round_no: Mapped[int] = mapped_column(Integer, default=0)
    error_message: Mapped[str | None] = mapped_column(String(1024), nullable=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)
    update_time: Mapped[datetime] = mapped_column(
        DateTime, default=datetime.now, onupdate=datetime.now
    )


class ScriptRevisionRow(Base):
    __tablename__ = "script_revision"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    task_id: Mapped[int] = mapped_column(BigInteger, index=True)
    script_name: Mapped[str] = mapped_column(String(64), index=True)
    owner_user_id: Mapped[int] = mapped_column(BigInteger, index=True)
    kind: Mapped[str] = mapped_column(String(16))
    content: Mapped[str] = mapped_column(Text)
    meta_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    round_no: Mapped[int] = mapped_column(Integer, default=1)
    static_status: Mapped[str | None] = mapped_column(String(16), nullable=True)
    static_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    ai_review_status: Mapped[str | None] = mapped_column(String(16), nullable=True)
    ai_review_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    test_status: Mapped[str | None] = mapped_column(String(16), nullable=True)
    test_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    quality_status: Mapped[str | None] = mapped_column(String(16), nullable=True)
    quality_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    status: Mapped[str] = mapped_column(String(24), default=REV_DRAFT)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)
    update_time: Mapped[datetime] = mapped_column(
        DateTime, default=datetime.now, onupdate=datetime.now
    )


class ScriptSourceRow(Base):
    __tablename__ = "script_source"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    script_name: Mapped[str] = mapped_column(String(64), unique=True, index=True)
    search_type: Mapped[str] = mapped_column(String(32))
    display_name: Mapped[str | None] = mapped_column(String(128), nullable=True)
    description: Mapped[str | None] = mapped_column(String(512), nullable=True)
    source_url: Mapped[str | None] = mapped_column(String(1024), nullable=True)
    owner_user_id: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    visibility: Mapped[str] = mapped_column(String(16), default=VISIBILITY_PRIVATE)
    status: Mapped[str] = mapped_column(String(16), default=SOURCE_ACTIVE)
    active_revision_id: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    content: Mapped[str] = mapped_column(Text)
    checksum: Mapped[str | None] = mapped_column(String(64), nullable=True)
    requires_auth: Mapped[bool] = mapped_column(Boolean, default=False)
    allowed_hosts: Mapped[str | None] = mapped_column(Text, nullable=True)
    filters: Mapped[str | None] = mapped_column(Text, nullable=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)
    update_time: Mapped[datetime] = mapped_column(
        DateTime, default=datetime.now, onupdate=datetime.now
    )


class ScriptRevisionEventRow(Base):
    __tablename__ = "script_revision_event"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    revision_id: Mapped[int] = mapped_column(BigInteger, index=True)
    round_no: Mapped[int | None] = mapped_column(Integer, nullable=True)
    event_type: Mapped[str] = mapped_column(String(32))
    actor: Mapped[str | None] = mapped_column(String(64), nullable=True)
    status: Mapped[str | None] = mapped_column(String(16), nullable=True)
    summary: Mapped[str | None] = mapped_column(String(512), nullable=True)
    detail_json: Mapped[str | None] = mapped_column(Text, nullable=True)
    model: Mapped[str | None] = mapped_column(String(64), nullable=True)
    tokens: Mapped[int | None] = mapped_column(Integer, nullable=True)
    duration_ms: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    create_time: Mapped[datetime] = mapped_column(DateTime, default=datetime.now)


def create_tables(engine) -> None:
    Base.metadata.create_all(engine)
    _migrate(engine)


def _migrate(engine) -> None:
    """轻量迁移：老库缺列时补齐（SQLite/MySQL 都支持的 ADD COLUMN）"""
    from sqlalchemy import text

    statements = [
        "ALTER TABLE script_dev_task ADD COLUMN source_script_name VARCHAR(64) NULL",
    ]
    for sql in statements:
        try:
            with engine.begin() as conn:
                conn.execute(text(sql))
        except Exception:
            pass  # 列已存在

