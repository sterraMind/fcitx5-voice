"""手机端 ASR HTTP 客户端：``GET /health`` 探测与 ``POST /v1/audio/transcriptions`` 转写。

错误统一抛出 :class:`AsrError`，``kind`` 取值：
``offline``（连接失败）、``timeout``（超时）、``auth``（401/403）、
``server``（5xx）、``response``（其他非 200 或响应缺 ``text``）。
"""

from __future__ import annotations

import requests


class AsrError(Exception):
    """携带错误分类的 ASR 客户端异常。"""

    def __init__(self, kind: str, message: str):
        super().__init__(message)
        self.kind = kind


class AsrClient:
    """对手机端本地 ASR HTTP 服务的最小封装。"""

    def __init__(
        self,
        server_url: str,
        token: str,
        timeout_sec: float = 30.0,
        session: requests.Session | None = None,
    ):
        self.server_url = server_url.rstrip("/")
        self.token = token
        self.timeout_sec = timeout_sec
        if session is None:
            session = requests.Session()
            # 音频只发往 tailnet 内自己的手机，绕过系统/环境代理，避免被第三方转发
            session.trust_env = False
        self.session = session

    def health(self) -> bool:
        """探测服务是否在线；非 200 视为对应错误。"""
        headers = {"Authorization": f"Bearer {self.token}"}
        try:
            resp = self.session.get(
                f"{self.server_url}/health", headers=headers, timeout=self.timeout_sec
            )
        except requests.Timeout as exc:
            raise AsrError("timeout", "健康检查超时") from exc
        except requests.RequestException as exc:
            raise AsrError("offline", "健康检查无法连接服务") from exc
        self._raise_for_status(resp, "健康检查")
        return True

    def transcribe(self, wav: bytes, model: str = "", language: str = "") -> str:
        """上传 WAV 音频并返回识别文本；连接失败重试 1 次。"""
        data: dict[str, str] = {"response_format": "json"}
        if model:
            data["model"] = model
        if language:
            data["language"] = language
        files = {"file": ("audio.wav", wav, "audio/wav")}
        headers = {"Authorization": f"Bearer {self.token}"}
        last_exc: Exception | None = None
        for _attempt in range(2):
            try:
                resp = self.session.post(
                    f"{self.server_url}/v1/audio/transcriptions",
                    data=data,
                    files=files,
                    headers=headers,
                    timeout=self.timeout_sec,
                )
            except requests.Timeout as exc:
                raise AsrError("timeout", "识别请求超时") from exc
            except requests.RequestException as exc:
                last_exc = exc
                continue
            text = self._parse(resp)
            return text
        raise AsrError("offline", "识别请求无法连接服务（已重试 1 次）") from last_exc

    def _parse(self, resp: requests.Response) -> str:
        self._raise_for_status(resp, "识别请求")
        try:
            payload = resp.json()
        except ValueError as exc:
            raise AsrError("response", "响应不是合法 JSON") from exc
        text = payload.get("text") if isinstance(payload, dict) else None
        if not isinstance(text, str):
            raise AsrError("response", "响应缺少 text 字段")
        return text

    @staticmethod
    def _raise_for_status(resp: requests.Response, action: str) -> None:
        if resp.status_code in (401, 403):
            raise AsrError("auth", "token 无效")
        if resp.status_code >= 500:
            raise AsrError("server", f"{action}返回服务端错误 {resp.status_code}")
        if resp.status_code != 200:
            raise AsrError("response", f"{action}返回 {resp.status_code}")
