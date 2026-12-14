import asyncio
import json
from uuid import uuid4

import httpx
import pytest
from test_tools import EVENT, HOLD, SEATS, SESSION

from booking.client import BackendError
from booking.model import Decision
from booking.service import Service
from booking.trace import Trace


def decision(action="options", **changes):
    defaults = dict.fromkeys(Decision.model_fields)
    return Decision.model_validate({**defaults, "action": action, "clear": [], **changes})


class Demo:
    def __init__(self, path):
        self.requests = []
        self.decisions = []
        self.contexts = []
        self.writes = []
        self.failures = []
        self.seats = SEATS.copy()
        self.user = "1"
        self.role = "USER"
        self.chat = str(uuid4())
        self.service = Service(
            trace=Trace(path), planner=self.plan, transport=httpx.MockTransport(self.http)
        )

    async def plan(self, data, turn, trace, usage):
        self.contexts.append(data)
        usage.update(input=10, output=3, cost=0.000021)
        return self.decisions.pop(0)

    def http(self, req):
        path = req.url.path.removeprefix("/api/v1")
        self.requests.append((req.method, path))
        if path == "/holds":
            self.writes.append(req)
            if self.failures:
                return self.failures.pop(0)
            return httpx.Response(201, json=HOLD)
        if path == "/me":
            return httpx.Response(200, json={"id": self.user, "role": self.role})
        return httpx.Response(
            200,
            json={
                "/events": [EVENT],
                "/events/11/sessions": [SESSION],
                "/sessions/21/seats": self.seats,
                "/holds/41": HOLD,
            }[path],
        )

    async def send(self, action="options", **changes):
        self.decisions.append(decision(action, **changes))
        return await self.service.chat("synthetic-session", self.chat, "private request")


@pytest.fixture
def demo(tmp_path):
    return Demo(tmp_path / "booking.db")


async def test_change_only_budget_then_reserve_same_option(demo):
    assert (
        await demo.send(
            keyword="Starlight", date="2099-01-01", quantity=2, adjacent=True, budget_yuan="239.99"
        )
    )["code"] == "no_seats"
    found = await demo.send(budget_yuan="240")
    assert found["code"] == "options"
    assert not demo.writes
    chosen = await demo.send("reserve", option=1)
    assert chosen["steps"] == ["hold_seats"]
    assert chosen["cards"][0]["optionId"] == found["cards"][0]["optionId"]
    assert chosen["cards"][0]["hold"] == HOLD
    assert demo.contexts[-1]["catalog_data"][0]["description"] == EVENT["description"]
    assert demo.contexts[-1]["current_filters"] == {
        "keyword": "Starlight",
        "date": "2099-01-01",
        "evening": False,
        "quantity": 2,
        "adjacent": True,
        "budget_minor": 24000,
        "section": None,
    }
    assert "synthetic-session" not in str(demo.contexts)
    replay = demo.service.trace.replay(chosen["turnId"])
    assert [row["name"] for row in replay] == ["model", "hold_seats"]
    assert sum(s["input"] for s in replay) == 10
    assert "synthetic-session" not in str(replay) and "private request" not in str(replay)


async def test_search_with_seat_filters_checks_inventory(demo):
    result = await demo.send("search", quantity=2, adjacent=True, budget_yuan="240")
    assert result["code"] == "options"
    assert result["steps"] == ["search_events", "find_seat_options"]
    assert not demo.writes


async def test_chat_rejects_missing_identity_and_untrusted_fields(demo, monkeypatch):
    from booking import app

    monkeypatch.setattr(app, "service", demo.service)
    transport = httpx.ASGITransport(app=app.app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as http:
        body = {"conversationId": demo.chat, "message": "Test"}
        assert (await http.post("/agent/chat", json=body)).status_code == 401
        http.headers["Authorization"] = "Bearer example"
        for extra in ({"userId": "1"}, {"message": "x" * 501}, {"price": "0"}):
            assert (await http.post("/agent/chat", json={**body, **extra})).status_code == 422
        assert not demo.requests
        demo.decisions.append(decision("options", quantity=2))
        response = await http.post("/agent/chat", json=body)
        assert response.headers["Cache-Control"] == "no-store"
        assert response.json()["code"] == "options"
        assert "synthetic-session" not in response.text
        demo.decisions.append(decision("reserve", option=1))
        http.headers["Accept"] = "application/x-ndjson"
        streamed = await http.post("/agent/chat", json=body)
        first, last = map(json.loads, streamed.text.splitlines())
        assert first == {"step": "hold_seats"}
        assert last["result"]["code"] == "held"
        demo.role = "ADMIN"
        assert (await http.post("/agent/chat", json=body)).status_code == 403


@pytest.mark.parametrize("changes", [{"quantity": 5}, {"budget_yuan": "1.111"}, {"date": "bad"}])
async def test_bad_filters_do_not_reach_inventory(demo, changes):
    assert (await demo.send("reserve", **changes))["code"] == "invalid"
    assert demo.requests == [("GET", "/me")]


async def test_conversation_is_scoped_to_verified_actor_and_rejects_admin(demo):
    await demo.send(quantity=2)
    demo.user = "2"
    assert (await demo.send("reserve", option=1))["code"] == "clarify"
    assert not demo.writes
    demo.role = "ADMIN"
    with pytest.raises(BackendError) as denied:
        await demo.send()
    assert denied.value.status == 403
    assert len(demo.contexts) == 2


async def test_hold_transport_error_keeps_original_key_and_body(demo):
    demo.failures.append(httpx.Response(502))
    assert (await demo.send("reserve", quantity=2))["code"] == "unknown"
    assert (await demo.send("reserve", quantity=3))["code"] == "unknown"
    assert (await demo.send("reserve"))["code"] == "held"
    a, b = demo.writes
    assert a.content == b.content
    assert a.headers["Idempotency-Key"] == b.headers["Idempotency-Key"]


async def test_mismatched_snapshot_cannot_be_confirmed_or_generate_a_new_key(demo):
    demo.failures.append(httpx.Response(201, json=dict(HOLD, sessionId="999")))
    unknown = await demo.send("reserve", quantity=2)
    assert unknown["code"] == "unknown" and not unknown["cards"]
    assert (await demo.send("reserve"))["code"] == "held"
    assert len({w.headers["Idempotency-Key"] for w in demo.writes}) == 1


async def test_same_conversation_serializes_reservations(demo):
    results = await asyncio.gather(
        demo.send("reserve", quantity=2), demo.send("reserve", quantity=2)
    )
    assert [r["code"] for r in results] == ["held", "hold"]
    assert len(demo.writes) == 1


async def test_deadline_and_decision_limits(demo, monkeypatch):
    monkeypatch.setattr("booking.flow.MAX_DECISIONS", 1)
    reply = await demo.send("reserve", quantity=2)
    assert reply["code"] == "limit" and reply["steps"] == ["search_events"]
    monkeypatch.setattr("booking.service.TURN_SECONDS", 0.01)

    async def slow(*_):
        await asyncio.sleep(5)

    demo.service.planner = slow
    with pytest.raises(TimeoutError):
        await demo.send()
    assert not demo.writes
