import base64

from app.llm.registry import LlmConfigRow
from app.memory.store import MessageRow, SessionRow
from app.studio.models import (
    ScriptDevTaskRow,
    ScriptRevisionEventRow,
    ScriptRevisionRow,
    ScriptSourceRow,
)
from app.support.cipher import CredentialCipher


def test_python_uses_java_ai_tables():
    assert SessionRow.__tablename__ == "chat_session"
    assert MessageRow.__tablename__ == "chat_message"
    assert LlmConfigRow.__tablename__ == "llm_config"
    assert ScriptDevTaskRow.__tablename__ == "script_dev_task"
    assert ScriptRevisionRow.__tablename__ == "script_revision"
    assert ScriptSourceRow.__tablename__ == "script_source"
    assert ScriptRevisionEventRow.__tablename__ == "script_revision_event"


def test_credential_cipher_roundtrip():
    key = base64.b64encode(b"0123456789abcdef0123456789abcdef").decode()
    cipher = CredentialCipher(key)
    encrypted = cipher.encrypt("hello-nexus")
    assert encrypted != "hello-nexus"
    assert cipher.decrypt(encrypted) == "hello-nexus"
