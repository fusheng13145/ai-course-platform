# -*- coding: utf-8 -*-
"""标准库 HTTP 客户端：cookie、XSRF-TOKEN、multipart 上传。"""
from __future__ import annotations

import http.cookiejar
import json
import mimetypes
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path
from typing import Any, Dict, Optional

from .common import DEFAULT_BASE_URL, DEFAULT_TIMEOUT, MAX_UPLOAD_BYTES, ApiError, BatchError, data_obj


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: D401
        return None


class ApiClient:
    def __init__(self, base_url: str = DEFAULT_BASE_URL, timeout: int = DEFAULT_TIMEOUT):
        self.base_url = base_url.rstrip("/")
        self.timeout = timeout
        self.cookies = http.cookiejar.CookieJar()
        self.opener = urllib.request.build_opener(
            urllib.request.HTTPCookieProcessor(self.cookies), _NoRedirect()
        )
        self.username: Optional[str] = None

    def _url(self, path: str, params: Optional[Dict[str, Any]] = None) -> str:
        if not path.startswith("/"):
            path = "/" + path
        url = self.base_url + path
        if params:
            clean = {k: v for k, v in params.items() if v is not None}
            if clean:
                url += "?" + urllib.parse.urlencode(clean)
        return url

    def _xsrf(self) -> Optional[str]:
        for cookie in self.cookies:
            if cookie.name == "XSRF-TOKEN" and cookie.value:
                return cookie.value
        return None

    def request(self, method: str, path: str, body: Optional[Dict[str, Any]] = None,
                params: Optional[Dict[str, Any]] = None,
                raw: Optional[bytes] = None,
                content_type: Optional[str] = None,
                retry_get: bool = False) -> Dict[str, Any]:
        headers = {"Accept": "application/json"}
        data = None
        if raw is not None:
            data = raw
            headers["Content-Type"] = content_type or "application/octet-stream"
        elif body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json"
        xsrf = self._xsrf()
        if xsrf:
            headers["X-XSRF-TOKEN"] = xsrf
        req = urllib.request.Request(self._url(path, params), data=data, headers=headers,
                                     method=method)
        attempts = 2 if retry_get else 1
        last: Optional[Exception] = None
        for attempt in range(attempts):
            try:
                resp = self.opener.open(req, timeout=self.timeout)
                status, text = resp.getcode(), resp.read().decode("utf-8", "replace")
                break
            except urllib.error.HTTPError as exc:
                status, text = exc.code, exc.read().decode("utf-8", "replace")
                break
            except (urllib.error.URLError, TimeoutError, OSError) as exc:
                last = exc
                if attempt + 1 < attempts:
                    time.sleep(0.4)
                    continue
                raise ApiError(method, path, 0, None, str(exc), transport=True) from exc
        else:  # pragma: no cover - 循环必然 break 或 raise
            raise ApiError(method, path, 0, None, str(last), transport=True)

        try:
            obj = json.loads(text)
        except json.JSONDecodeError:
            obj = {"_raw": text[:500]}
        if not isinstance(obj, dict):
            obj = {"data": obj}
        code = obj.get("code")
        if status >= 400 or (isinstance(code, int) and code >= 400):
            message = str(obj.get("message") or obj.get("msg") or obj.get("_raw") or "")
            raise ApiError(method, path, status, code, message)
        return obj

    def login(self, username: str, password: str) -> Dict[str, Any]:
        self.username = username
        obj = self.request("POST", "/auth/login", {"username": username, "password": password})
        data = data_obj(obj)
        # 登录响应为 {token, refreshToken, user:{id,...}}；token 已由 HttpOnly Cookie 带走。
        user = data.get("user") if isinstance(data, dict) and isinstance(data.get("user"), dict) else data
        if not isinstance(user, dict) or user.get("id") is None:
            raise BatchError("登录响应缺少用户信息，无法确认会话")
        return user

    def get(self, path: str, params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        return self.request("GET", path, params=params, retry_get=True)

    def post(self, path: str, body: Optional[Dict[str, Any]] = None,
             params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        return self.request("POST", path, body=body, params=params)

    def put(self, path: str, body: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        return self.request("PUT", path, body=body)

    def patch(self, path: str, body: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        return self.request("PATCH", path, body=body)

    def delete(self, path: str, params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        return self.request("DELETE", path, params=params)

    def upload(self, path: str, file_path: Path,
               params: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
        raw = file_path.read_bytes()
        if len(raw) > MAX_UPLOAD_BYTES:
            raise BatchError(f"文件超过 50MB：{file_path}")
        boundary = "----aicoursebatch" + uuid.uuid4().hex
        content_type = mimetypes.guess_type(file_path.name)[0] or "application/octet-stream"
        filename = file_path.name.replace('"', "_")
        body = (
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="file"; filename="{filename}"\r\n'
            f"Content-Type: {content_type}\r\n\r\n"
        ).encode("utf-8") + raw + f"\r\n--{boundary}--\r\n".encode("utf-8")
        return self.request("POST", path, params=params, raw=body,
                            content_type=f"multipart/form-data; boundary={boundary}")
