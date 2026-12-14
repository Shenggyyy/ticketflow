import json
from uuid import uuid4

import httpx
import pytest
from pydantic import ValidationError

from booking.config import backend_url
from booking.model import (
    FUNCTIONS,
    Discovery,
    Needs,
    ToolCall,
    context,
    decide,
    parse_action,
    request_body,
)
from booking.tools import SCHEMAS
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
        Discovery.model_validate(
            {**dict.fromkeys(Discovery.model_fields), "goal": "options", "clear": [], **extra}
        )


async def test_bounded_request_and_metered_usage_before_parsing(monkeypatch, tmp_path):
    trace = Trace(tmp_path / "budget.db")
    credential = uuid4().hex
    monkeypatch.setenv("OPENAI_API_KEY", credential)
    data = context("release", Needs(), True)
    data.update(history=[{"user": "座" * 300}] * 20, allowed=["release_hold"], required=True)
    usage = {}

    async def respond(self, url, *, content, headers):
        assert trace.summary()["reserved_usd"] == 0.005
        assert not self.follow_redirects
        assert len(content) <= 16000 and credential.encode() not in content
        assert headers["Authorization"].endswith(credential)
        request = json.loads(content)
        assert not request["store"]
        assert request["tool_choice"] == "required"
        assert request["parallel_tool_calls"] is False
        assert request["tools"][0]["function"]["name"] == "release_hold"
        assert request["max_completion_tokens"] == 384
        assert json.loads(request["messages"][1]["content"])["message"] == "release"
        return httpx.Response(
            200,
            json={
                "usage": {
                    "prompt_tokens": 100,
                    "completion_tokens": 10,
                    "prompt_tokens_details": {"cached_tokens": 40},
                },
                "choices": [{"message": {"content": '{"action":"pay"}'}}],
            },
        )

    monkeypatch.setattr(httpx.AsyncClient, "post", respond)
    with pytest.raises(ValueError):
        await decide(data, "one", trace, usage)
    assert usage == {
        "calls": 1,
        "missing": 0,
        "input": 100,
        "cached": 40,
        "output": 10,
        "cost": 0.000093,
    }


async def test_missing_credentials_never_reserve_budget(monkeypatch, tmp_path):
    trace = Trace(tmp_path / "budget.db")
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    with pytest.raises(RuntimeError, match="credentials"):
        await decide({}, "one", trace, {})
    assert trace.summary()["reserved_usd"] == 0


def test_only_strict_functions_with_no_model_control_of_identity_or_seat_ids():
    body = json.loads(request_body({"allowed": list(FUNCTIONS)}))
    functions = [tool["function"] for tool in body["tools"]]
    assert {f["name"] for f in functions} == SCHEMAS.keys()
    for function in functions:
        schema = function["parameters"]
        assert function["strict"] and not schema["additionalProperties"]
        assert set(schema.get("required", [])) == schema["properties"].keys()
        assert not {"user_id", "hold_id", "option_id", "seat_ids", "price"}.intersection(
            schema["properties"]
        )


def test_context_truncates_old_pairs_preserving_latest_tool_call():
    pairs = []
    for i in range(8):
        action = ToolCall(id=f"step_{i}", name="get_hold", arguments={})
        pairs.extend(action.exchange({"text": "座" * 1800}))
    encoded = request_body({"messages": pairs, "history": [{"user": "查票"}]})
    assert len(encoded) <= 16000
    messages = json.loads(encoded)["messages"][2:]
    assert 2 <= len(messages) < len(pairs)
    assert messages[-1]["tool_call_id"] == "step_7"
    for call, tool in zip(messages[::2], messages[1::2], strict=True):
        assert call["tool_calls"][0]["id"] == tool["tool_call_id"]


@pytest.mark.parametrize(
    "name,arguments,count",
    [
        ("pay", {}, 1),
        ("get_hold", {"user_id": "3"}, 1),
        ("hold_seats", {"option": 1}, 1),
        ("get_hold", {}, 2),
    ],
)
def test_untrusted_or_parallel_calls_are_rejected(name, arguments, count):
    call = {
        "id": "call_1",
        "type": "function",
        "function": {"name": name, "arguments": json.dumps(arguments)},
    }
    with pytest.raises(ValueError):
        parse_action({"message": {"tool_calls": [call] * count}}, ["get_hold"])


@pytest.mark.parametrize("content", ["已经为你预留了。", "Payment confirmed", "Seats booked."])
def test_model_cannot_report_transaction_success(content):
    with pytest.raises(ValueError):
        parse_action({"message": {"content": content}}, [])


async def test_transport_failure_consumes_one_slot_without_inventing_tokens(monkeypatch, tmp_path):
    trace = Trace(tmp_path / "budget.db")
    monkeypatch.setenv("OPENAI_API_KEY", uuid4().hex)

    async def fail(*args, **kwargs):
        raise httpx.ReadTimeout("timeout")

    monkeypatch.setattr(httpx.AsyncClient, "post", fail)
    usage = {}
    with pytest.raises(RuntimeError, match="unavailable"):
        await decide({}, "lost", trace, usage)
    assert usage == {"calls": 1, "missing": 1}
    assert trace.summary()["missing"] == 1
