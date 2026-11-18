from types import SimpleNamespace

from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from app.memory.store import Base
from app.studio.models import ScriptSourceRow
from app.studio.pipeline import is_public_http_url
from app.studio.store import StudioStore
from app.tools.registry import ToolRegistry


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
