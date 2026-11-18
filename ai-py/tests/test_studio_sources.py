from types import SimpleNamespace

from sqlalchemy import BigInteger, create_engine
from sqlalchemy.ext.compiler import compiles
from sqlalchemy.orm import Session

from app.memory.store import Base, SqlStore
from app.studio.models import ScriptSourceRow
from app.studio.pipeline import is_public_http_url, run_script_task
from app.studio.store import StudioStore
from app.tools.registry import ToolRegistry


@compiles(BigInteger, "sqlite")
def _bigint_as_integer(type_, compiler, **kw):
    # SQLite 只有 INTEGER PRIMARY KEY 才会自增，测试库按 INTEGER 建表
    return "INTEGER"


class _FakeLlm:
    def complete(self, role, system_prompt, user_prompt):
        assert role == "reviewer"
        return '{"safe": true, "reasons": []}', "fake-model"


class _FakeStudio:
    def __init__(self):
        self.created = []

    def count_active_tasks(self, owner_user_id):
        return 0

    def create_task(self, owner_user_id, kind, target_url, requirement, visibility,
                    source_script_name=""):
        self.created.append((owner_user_id, kind, target_url, visibility, source_script_name))
        return SimpleNamespace(id=11, task_no="demo-0101-a1", kind=kind, status="QUEUED")


class _FakeExecutor:
    def __init__(self):
        self.calls = []

    def submit(self, fn, *args):
        self.calls.append((fn, args))


def _registry(studio=None, executor=None):
    return ToolRegistry(None, None, "session", 9, "trace", _FakeLlm(), studio, executor)


def test_review_script_tool_returns_verdict_instead_of_crashing():
    result = _registry().execute("reviewScript", {"scriptContent": "function search(){}"})
    assert '"safe": true' in result


def test_create_script_task_tool_submits_background_job():
    studio = _FakeStudio()
    executor = _FakeExecutor()
    registry = _registry(studio, executor)

    result = registry.execute("createScriptTask", {
        "kind": "FIX",
        "sourceScriptName": "pixiv",
        "targetUrl": "https://example.com",
        "visibility": "PRIVATE",
    })

    assert '"taskNo": "demo-0101-a1"' in result
    assert studio.created == [(9, "FIX", "https://example.com", "PRIVATE", "pixiv")]
    assert len(executor.calls) == 1


def test_create_script_task_requires_source_name_for_fix():
    studio = _FakeStudio()
    executor = _FakeExecutor()
    registry = _registry(studio, executor)

    result = registry.execute("createScriptTask", {
        "kind": "FIX",
        "targetUrl": "https://example.com",
    })

    assert "sourceScriptName" in result
    assert studio.created == []
    assert executor.calls == []


def _source(source_id, owner, visibility):
    return ScriptSourceRow(
        id=source_id,
        script_name=f"src{source_id}",
        search_type="illustration",
        display_name=f"源{source_id}",
        owner_user_id=owner,
        visibility=visibility,
        status="ACTIVE",
        content="/* nexus-script {\"name\":\"src\"} */",
    )


def test_list_sources_only_returns_current_users_sources():
    engine = create_engine("sqlite://")
    Base.metadata.create_all(engine)
    with Session(engine) as session:
        session.add_all([
            _source(1, 7, "PUBLIC"),
            _source(2, 8, "PUBLIC"),
            _source(3, 8, "PRIVATE"),
        ])
        session.commit()
    store = StudioStore(engine)

    mine = store.list_sources(8)

    assert [item["id"] for item in mine] == [3, 2]
    assert all(item["ownerUserId"] == 8 for item in mine)

def test_recon_url_policy_blocks_private_targets():
    assert is_public_http_url("http://127.0.0.1/") is False
    assert is_public_http_url("http://169.254.169.254/latest/meta-data") is False
    assert is_public_http_url("http://[::1]/") is False
    assert is_public_http_url("file:///etc/passwd") is False
    assert is_public_http_url("not-a-url") is False


def test_recon_url_policy_rejects_malformed_ports_without_raising():
    # 非法端口/非法 IPv6 字面量曾直接抛 ValueError，导致侦察线程中断、任务永久 RUNNING
    assert is_public_http_url("http://example.com:99999/") is False
    assert is_public_http_url("http://example.com:abc/") is False
    assert is_public_http_url("http://[::1") is False


class _TaskState:
    def __init__(self):
        self.id = 1
        self.task_no = "demo-0101-a1"
        self.kind = "NEW"
        self.target_url = ""
        self.requirement = ""
        self.source_script_name = None
        self.visibility = "PRIVATE"
        self.owner_user_id = 9
        self.round_no = 0
        self.status = "QUEUED"
        self.stage = "QUEUED"


class _CanceledStore:
    def __init__(self):
        self.task = _TaskState()
        self.canceled = False
        self.updates = []

    def get_task(self, task_id):
        if self.canceled:
            self.task.status = "CANCELED"
        return self.task

    def mark_running(self, task_id):
        self.task.status = "RUNNING"
        return True

    def get_source_by_name(self, name):
        return None

    def update_task(self, task_id, **values):
        self.updates.append(values)
        if "status" in values:
            self.task.status = values["status"]

    def update_revision(self, *args, **kwargs):
        pass

    def create_revision(self, **kwargs):
        raise RuntimeError("boom")


class _CancelLlm:
    def __init__(self, store):
        self.store = store

    def complete(self, role, system_prompt, user_prompt):
        self.store.canceled = True
        return "```js\nfunction search(k, p, o){ return {items: []}; }\n```", "fake-model"


def test_canceled_task_is_not_marked_failed_when_stage_raises():
    store = _CanceledStore()
    run_script_task(store, _CancelLlm(store), None, store.task.id)

    assert store.task.status == "CANCELED"
    assert all(value.get("status") != "FAILED" for value in store.updates)

def test_delete_session_removes_messages_and_recreates_cleanly():
    store = SqlStore("sqlite://")

    assert store.ensure_session("s-1", 7) == 7
    store.append_message("s-1", "user", "hello")
    assert len(store.list_messages("s-1")) == 1

    assert store.delete_session("s-1", 7) is True
    assert store.session_owner("s-1") is None
    assert store.list_messages("s-1") == []

    # 同一 sessionKey 再次使用应视为新会话，而不是撞唯一键或读到旧消息
    assert store.ensure_session("s-1", 7) == 7
    assert store.list_messages("s-1") == []
