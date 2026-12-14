"""A request-scoped client for the customer API."""

import re

import httpx

READ = re.compile(
    r"/(?:me(?:/orders|/tickets)?|events(?:/[1-9][0-9]{0,18}(?:/sessions)?)?"
    r"|sessions/[1-9][0-9]{0,18}/seats|holds/[1-9][0-9]{0,18})"
)


class BackendError(Exception):
    def __init__(self, status: int, code: str):
        self.status = status
        self.code = code
        super().__init__(code)


class Client:
    def __init__(self, http: httpx.AsyncClient, token: str):
        self.http = http
        self._token = token

    async def request(self, method: str, path: str, *, params=None, body=None, key=None):
        allowed = (
            (method == "GET" and READ.fullmatch(path))
            or (method == "POST" and path == "/holds" and key)
            or (method == "DELETE" and re.fullmatch(r"/holds/[1-9][0-9]{0,18}", path))
        )
        if not allowed:
            raise ValueError("Unsupported operation")
        headers = {"Authorization": f"Bearer {self._token}"}
        if key:
            headers["Idempotency-Key"] = key
        try:
            response = await self.http.request(
                method,
                "/api/v1" + path,
                headers=headers,
                params=params,
                json=body,
                follow_redirects=False,
            )
        except httpx.HTTPError:
            raise BackendError(502, "TRANSPORT_ERROR") from None
        if not response.is_success:
            try:
                code = response.json()["code"]
                if not isinstance(code, str) or not re.fullmatch(r"[A-Z_]{1,64}", code):
                    code = "BACKEND_ERROR"
            except (ValueError, TypeError, KeyError):
                code = "BACKEND_ERROR"
            raise BackendError(response.status_code, code)
        if response.status_code == 204:
            return None
        try:
            return response.json()
        except ValueError:
            raise BackendError(502, "INVALID_RESPONSE") from None
