import json
from uuid import uuid4

import httpx
import pytest
from pydantic import ValidationError

from booking.config import backend_url
from booking.model import Decision, Needs, context, decide
from booking.trace import Trace


@pytest.mark.parametrize(
    "origin", ["https://external.invalid", "http://user@localhost", "http://localhost/path"]
)
def test_java_origin_restricted_to_loopback(monkeypatch, origin):
    monkeypatch.setenv("TICKETFLOW_BACKEND_URL", origin)
    with pytest.raises(ValueError):
        backend_url()


@pytest.mark.parametrize(
    "extra", [{"action": "pay"}, {"price": "0"}, {"user_id": "1"}, {"quantity": True}]
)
def test_unsupported_decision_fields_are_rejected(extra):
    with pytest.raises(ValidationError):
        Decision.model_validate(
            {**dict.fromkeys(Decision.model_fields), "action": "options", "clear": [], **extra}
        )


async def test_bounded_request_and_metered_usage_before_parsing(monkeypatch, tmp_path):
    trace = Trace(tmp_path / "budget.db")
    credential = uuid4().hex
    monkeypatch.setenv("OPENAI_API_KEY", credential)
    data = context("release", Needs(), [{"description": "座" * 4000}] * 3, True)
    usage = {}

    async def respond(self, url, *, content, headers):
        assert trace.summary()["reserved_usd"] == 0.02
        assert not self.follow_redirects
        assert len(content) <= 16000 and credential.encode() not in content
        assert headers["Authorization"].endswith(credential)
        request = json.loads(content)
        assert not request["store"]
        assert request["max_completion_tokens"] == 384
        assert json.loads(request["messages"][1]["content"])["message"] == "release"
        return httpx.Response(
            200,
            json={
                "usage": {"prompt_tokens": 100, "completion_tokens": 10},
                "choices": [{"message": {"content": '{"action":"pay"}'}}],
            },
        )

    monkeypatch.setattr(httpx.AsyncClient, "post", respond)
    with pytest.raises(ValidationError):
        await decide(data, "one", trace, usage)
    assert usage == {"input": 100, "output": 10, "cost": 0.00012}


async def test_missing_credentials_never_reserve_budget(monkeypatch, tmp_path):
    trace = Trace(tmp_path / "budget.db")
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    with pytest.raises(RuntimeError, match="credentials"):
        await decide({}, "one", trace, {})
    assert trace.summary()["reserved_usd"] == 0
