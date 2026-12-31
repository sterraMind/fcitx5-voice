"""client.py 单元测试：用本地 mock HTTP 服务器验证请求体、鉴权头与错误分类。"""

from __future__ import annotations

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import pytest
import requests

from voice_input.client import AsrClient, AsrError


class MockHandler(BaseHTTPRequestHandler):
    """可按测试配置的 mock 服务；请求记录在类属性 requests_log。"""

    health_status = 200
    transcribe_status = 200
    transcribe_payload: dict = {"text": "你好，世界。"}
    transcribe_delay = 0.0
    fail_first_post = False
    requests_log: list[dict] = []
    post_count = 0

    def log_message(self, *args) -> None:  # 静默默认日志
        pass

    def _record(self, body: bytes = b"") -> None:
        MockHandler.requests_log.append(
            {
                "method": self.command,
                "path": self.path,
                "authorization": self.headers.get("Authorization"),
                "content_type": self.headers.get("Content-Type"),
                "body": body,
            }
        )

    def _respond(self, status: int, payload: bytes) -> None:
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self) -> None:
        self._record()
        if self.path == "/health":
            self._respond(MockHandler.health_status, b'{"status": "ok"}')
        else:
            self._respond(404, b"{}")

    def do_POST(self) -> None:
        length = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(length)
        self._record(body)
        if MockHandler.fail_first_post and MockHandler.post_count == 0:
            MockHandler.post_count += 1
            self.close_connection = True  # 不回应直接断开，模拟连接中断
            return
        if MockHandler.transcribe_delay:
            time.sleep(MockHandler.transcribe_delay)
        if self.path == "/v1/audio/transcriptions":
            self._respond(MockHandler.transcribe_status, json.dumps(MockHandler.transcribe_payload).encode("utf-8"))
        else:
            self._respond(404, b"{}")


class MockServer:
    def __init__(self):
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), MockHandler)
        self.server.handle_error = lambda request, client_address: None  # 断连场景不打印报错栈
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def stop(self) -> None:
        self.server.shutdown()
        self.server.server_close()


@pytest.fixture()
def mock():
    MockHandler.requests_log = []
    MockHandler.post_count = 0
    MockHandler.health_status = 200
    MockHandler.transcribe_status = 200
    MockHandler.transcribe_payload = {"text": "你好，世界。"}
    MockHandler.transcribe_delay = 0.0
    MockHandler.fail_first_post = False
    server = MockServer()
    yield server
    server.stop()


def make_client(server: MockServer, **kwargs) -> AsrClient:
    return AsrClient(f"http://127.0.0.1:{server.port}", "secret-token", **kwargs)


def test_health_sends_bearer_and_returns_true(mock):
    assert make_client(mock).health() is True
    req = MockHandler.requests_log[0]
    assert req["method"] == "GET"
    assert req["path"] == "/health"
    assert req["authorization"] == "Bearer secret-token"


def test_health_401_classified_auth(mock):
    MockHandler.health_status = 401
    with pytest.raises(AsrError) as excinfo:
        make_client(mock).health()
    assert excinfo.value.kind == "auth"


def test_transcribe_returns_text(mock):
    assert make_client(mock).transcribe(b"RIFF....WAVDATA") == "你好，世界。"


def test_transcribe_request_shape(mock):
    make_client(mock).transcribe(b"RIFF....WAVDATA")
    req = MockHandler.requests_log[0]
    assert req["method"] == "POST"
    assert req["path"] == "/v1/audio/transcriptions"
    assert req["authorization"] == "Bearer secret-token"
    assert req["content_type"].startswith("multipart/form-data")
    body = req["body"]
    assert b'name="file"' in body
    assert b'filename="audio.wav"' in body
    assert b"audio/wav" in body
    assert b"RIFF....WAVDATA" in body  # 音频字节完整随 multipart 上传
    assert b"response_format" in body


def test_transcribe_401_classified_auth(mock):
    MockHandler.transcribe_status = 401
    with pytest.raises(AsrError) as excinfo:
        make_client(mock).transcribe(b"x")
    assert excinfo.value.kind == "auth"


def test_transcribe_500_classified_server(mock):
    MockHandler.transcribe_status = 500
    with pytest.raises(AsrError) as excinfo:
        make_client(mock).transcribe(b"x")
    assert excinfo.value.kind == "server"


def test_transcribe_400_classified_response(mock):
    MockHandler.transcribe_status = 400
    with pytest.raises(AsrError) as excinfo:
        make_client(mock).transcribe(b"x")
    assert excinfo.value.kind == "response"


def test_transcribe_missing_text_classified_response(mock):
    MockHandler.transcribe_payload = {"unexpected": 1}
    with pytest.raises(AsrError) as excinfo:
        make_client(mock).transcribe(b"x")
    assert excinfo.value.kind == "response"


def test_transcribe_timeout_classified_timeout(mock):
    MockHandler.transcribe_delay = 1.0
    client = AsrClient(f"http://127.0.0.1:{mock.port}", "t", timeout_sec=0.2)
    with pytest.raises(AsrError) as excinfo:
        client.transcribe(b"x")
    assert excinfo.value.kind == "timeout"


class FakeSession:
    """确定性模拟连接失败/超时的 Session，替代对关闭端口的时序依赖。"""

    def __init__(self, exc: Exception, fail_times: int = 2):
        self.exc = exc
        self.fail_times = fail_times
        self.post_calls = 0
        self.get_calls = 0

    def _maybe_fail(self) -> None:
        if self.post_calls <= self.fail_times:
            raise self.exc

    def post(self, *args, **kwargs):
        self.post_calls += 1
        self._maybe_fail()

        class FakeResponse:
            status_code = 200

            def json(self):
                return {"text": "恢复"}

        return FakeResponse()

    def get(self, *args, **kwargs):
        self.get_calls += 1
        raise self.exc


def test_transcribe_connection_error_retries_then_succeeds(mock):
    MockHandler.fail_first_post = True
    text = make_client(mock).transcribe(b"retry-me")
    assert text == "你好，世界。"
    post_requests = [r for r in MockHandler.requests_log if r["method"] == "POST"]
    assert len(post_requests) == 2  # 第一次中断 + 重试成功


def test_transcribe_connection_error_exhausts_retry_classified_offline():
    # 连接失败重试 1 次后仍失败 → offline
    session = FakeSession(requests.exceptions.ConnectionError("refused"), fail_times=2)
    client = AsrClient("http://127.0.0.1:9", "t", timeout_sec=1, session=session)
    with pytest.raises(AsrError) as excinfo:
        client.transcribe(b"x")
    assert excinfo.value.kind == "offline"
    assert session.post_calls == 2


def test_health_connection_error_classified_offline():
    session = FakeSession(requests.exceptions.ConnectionError("refused"))
    client = AsrClient("http://127.0.0.1:9", "t", timeout_sec=1, session=session)
    with pytest.raises(AsrError) as excinfo:
        client.health()
    assert excinfo.value.kind == "offline"
    assert session.get_calls == 1
