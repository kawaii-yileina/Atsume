import httpx
import pytest

from app.config import Settings
from app.tools.client import ToolClient, ToolError, ToolUnavailable


def _settings() -> Settings:
    settings = Settings()
    settings.java_base_url = "http://java.test"
    settings.internal_token = "token"
    settings.tool_http_timeout_seconds = 1
    return settings


def test_tool_client_forwards_internal_headers_and_unwraps_data():
    def handler(request: httpx.Request) -> httpx.Response:
        assert request.url.path == "/api/internal/tools/call"
        assert request.headers["x-internal-token"] == "token"
        assert request.headers["x-user-id"] == "9"
        assert request.headers["x-trace-id"] == "trace"
        assert request.read().decode("utf-8") == '{"tool":"health","payload":{"a":1}}'
        return httpx.Response(200, json={"code": 0, "data": {"status": "UP"}, "message": "ok"})

    client = ToolClient(_settings(), httpx.MockTransport(handler))
    assert client.call("health", {"a": 1}, 9, "trace") == {"status": "UP"}


def test_tool_client_rejects_business_error():
    def handler(_: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"code": 40100, "data": None, "message": "bad"})

    client = ToolClient(_settings(), httpx.MockTransport(handler))
    with pytest.raises(ToolError) as error:
        client.call("health", {}, 0)
    assert error.value.code == 40100


def test_tool_client_marks_network_failure_unavailable():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("down", request=request)

    client = ToolClient(_settings(), httpx.MockTransport(handler))
    with pytest.raises(ToolUnavailable):
        client.call("health", {}, 0)
