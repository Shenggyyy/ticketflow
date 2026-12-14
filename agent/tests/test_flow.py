import asyncio
import json
from copy import deepcopy
from uuid import uuid4

import httpx
import pytest
from test_tools import EVENT, HOLD, SEATS, SESSION

from booking.client import BackendError
from booking.model import Discovery, ToolCall
from booking.service import Service
from booking.trace import Trace


def decision(action="options", **changes):
    if action in ("options", "search", "reserve") and "option" not in changes:
        args = {**dict.fromkeys(Discovery.model_fields), "goal": action, "clear": [], **changes}
        return ToolCall(id="call_1", name="search_events", arguments=args)
    name = {
        "reserve": "hold_seats",
        "release": "release_hold",
        "orders": "list_my_orders",
        "tickets": "list_my_tickets",
    }[action]
    return ToolCall(id="call_1", name=name, arguments=changes)


class Demo:
    def __init__(self, path):
        self.requests = []
        self.decisions = {}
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
        self.contexts.append(deepcopy(data))
        usage.update(input=10, output=3, cost=0.000021, calls=1, missing=0)
        allowed = data["allowed"]
        if not allowed or data["outcome"] == "hold":
            return "已查询符合条件的座位。"
        if not data["messages"]:
            first = self.decisions[data["message"]]
            if first.name == "release_hold" and not data["has_hold"]:
                return ToolCall(id="call_1", name="get_hold", arguments={})
            if (
                first.name == "search_events"
                and "search_events" not in allowed
                and "get_hold" in allowed
            ):
                return ToolCall(id="call_1", name="get_hold", arguments={})
            return first
        # Each tool result drives a fresh decision, including a conflict replan.
        [name] = allowed
        args = {
            "find_seat_options": {"session_id": SESSION["id"]},
            "hold_seats": {"option": 1},
            "get_hold": {},
        }[name]
        return ToolCall(id=f"call_{1 + len(data['messages']) // 2}", name=name, arguments=args)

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
        if req.method == "DELETE" and path == "/holds/41":
            return httpx.Response(204)
        return httpx.Response(
            200,
            json={
                "/events": [EVENT],
                "/events/11/sessions": [SESSION],
                "/sessions/21/seats": self.seats,
                "/holds/41": HOLD,
                "/me/orders": [
                    {"id": "72", "currency": "CNY", "totalAmountMinor": "24000", "status": "PAID"}
                ],
                "/me/tickets": [
                    dict(
                        SESSION,
                        status="ISSUED",
                        eventName="Starlight",
                        sectionName="A",
                        rowLabel="L",
                        seatNumber="2",
                    )
                ],
            }[path],
        )

    async def send(self, message, action="options", **changes):
        self.decisions[message] = decision(action, **changes)
        return await self.service.chat("synthetic-session", self.chat, message)


@pytest.fixture
def demo(tmp_path):
    return Demo(tmp_path / "booking.db")


async def test_change_only_budget_then_reserve_same_option(demo):
    assert (
        await demo.send(
            "查 Starlight 2099-01-01 两张连座，预算239.99元",
            keyword="Starlight",
            date="2099-01-01",
            quantity=2,
            adjacent=True,
            budget_yuan="239.99",
        )
    )["code"] == "no_seats"
    found = await demo.send("预算改为240元", budget_yuan="240")
    assert found["code"] == "options"
    assert not demo.writes
    chosen = await demo.send("帮我预留第1个方案", "reserve", option=1)
    assert chosen["steps"] == ["hold_seats"]
    assert chosen["cards"][0]["optionId"] == found["cards"][0]["optionId"]
    assert chosen["cards"][0]["hold"] == HOLD
    search_result = demo.contexts[1]["messages"][-1]
    assert search_result["role"] == "tool"
    assert (
        json.loads(search_result["content"])["sessions"][0]["description"] == EVENT["description"]
    )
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
    assert "synthetic-session" not in str(replay) and "帮我预留第1个方案" not in str(replay)


async def test_search_with_seat_filters_checks_inventory(demo):
    result = await demo.send(
        "查两张连座，总价240元以内", "search", quantity=2, adjacent=True, budget_yuan="240"
    )
    assert result["code"] == "options"
    assert result["steps"] == ["search_events", "find_seat_options"]
    assert not demo.writes


async def test_chat_rejects_missing_identity_and_untrusted_fields(demo, monkeypatch):
    from booking import app

    monkeypatch.setitem(app.app.dependency_overrides, app.get_service, lambda: demo.service)
    transport = httpx.ASGITransport(app=app.app)
    async with httpx.AsyncClient(transport=transport, base_url="http://test") as http:
        body = {"conversationId": demo.chat, "message": "查两张票"}
        assert (await http.post("/agent/chat", json=body)).status_code == 401
        http.headers["Authorization"] = "Bearer example"
        for extra in ({"userId": "1"}, {"message": "x" * 501}, {"price": "0"}):
            assert (await http.post("/agent/chat", json={**body, **extra})).status_code == 422
        assert not demo.requests
        demo.decisions[body["message"]] = decision("options", quantity=2)
        response = await http.post("/agent/chat", json=body)
        assert response.headers["Cache-Control"] == "no-store"
        assert response.json()["code"] == "options"
        assert "synthetic-session" not in response.text
        body["message"] = "帮我预留第1个方案"
        demo.decisions[body["message"]] = decision("reserve", option=1)
        http.headers["Accept"] = "application/x-ndjson"
        streamed = await http.post("/agent/chat", json=body)
        first, last = map(json.loads, streamed.text.splitlines())
        assert first == {"step": "hold_seats"}
        assert last["result"]["code"] == "held"
        demo.role = "ADMIN"
        assert (await http.post("/agent/chat", json=body)).status_code == 403


@pytest.mark.parametrize(
    "message,changes",
    [
        ("请预留5张票", {"quantity": 5}),
        ("请预留预算1.111元的票", {"budget_yuan": "1.111"}),
        ("请预留日期为bad的票", {"date": "bad"}),
    ],
)
async def test_bad_filters_do_not_reach_inventory(demo, message, changes):
    assert (await demo.send(message, "reserve", **changes))["code"] == "invalid"
    assert demo.requests == [("GET", "/me")]


async def test_conversation_is_scoped_to_verified_actor_and_rejects_admin(demo):
    await demo.send("查两张票", quantity=2)
    demo.user = "2"
    assert (await demo.send("帮我预留第1个方案", "reserve", option=1))["code"] == "invalid"
    assert not demo.writes
    assert not demo.contexts[-1]["history"]
    calls = len(demo.contexts)
    demo.role = "ADMIN"
    with pytest.raises(BackendError) as denied:
        await demo.send("查两张票", quantity=2)
    assert denied.value.status == 403
    assert len(demo.contexts) == calls


async def test_hold_transport_error_keeps_original_key_and_body(demo):
    demo.failures.append(httpx.Response(502))
    assert (await demo.send("请预留2张票", "reserve", quantity=2))["code"] == "unknown"
    assert (await demo.send("请预留3张票", "reserve", quantity=3))["code"] == "unknown"
    assert (await demo.send("重试预留", "reserve", option=1))["code"] == "held"
    a, b = demo.writes
    assert a.content == b.content
    assert a.headers["Idempotency-Key"] == b.headers["Idempotency-Key"]


async def test_mismatched_snapshot_cannot_be_confirmed_or_generate_a_new_key(demo):
    demo.failures.append(httpx.Response(201, json=dict(HOLD, sessionId="999")))
    unknown = await demo.send("请预留2张票", "reserve", quantity=2)
    assert unknown["code"] == "unknown" and not unknown["cards"]
    assert (await demo.send("请预留2张票", "reserve", quantity=2))["code"] == "held"
    assert len({w.headers["Idempotency-Key"] for w in demo.writes}) == 1


async def test_same_conversation_serializes_reservations(demo):
    results = await asyncio.gather(
        demo.send("请预留2张票", "reserve", quantity=2),
        demo.send("请预留2张票", "reserve", quantity=2),
    )
    assert [r["code"] for r in results] == ["held", "hold"]
    assert len(demo.writes) == 1


@pytest.mark.parametrize("conflicts", [1, 2, 3])
async def test_replan_only_with_disjoint_seats_and_stop_after_two_replans(demo, conflicts):
    # Even a stale seat map showing the original seats must not cause a repeat.
    for n in range(3, 9):
        demo.seats.append(dict(SEATS[0], id=str(n + 30), positionInRow=n, seatNumber=str(n)))
    demo.failures = [
        httpx.Response(409, json={"code": "SEAT_UNAVAILABLE"}) for _ in range(conflicts)
    ]
    ids = [str(31 + conflicts * 2), str(32 + conflicts * 2)]
    new_hold = dict(HOLD, items=[dict(HOLD["items"][0], sessionSeatId=i) for i in ids])
    demo.failures.append(httpx.Response(201, json=new_hold))
    reply = await demo.send(
        "请预留2张连座，预算240元", "reserve", quantity=2, adjacent=True, budget_yuan="240"
    )
    attempts = min(conflicts + 1, 3)
    assert len(demo.writes) == attempts
    assert all(c["goal"] == "reserve" for c in demo.contexts[1:])
    assert reply["steps"] == ["search_events"] + ["find_seat_options", "hold_seats"] * attempts
    assert len({w.headers["Idempotency-Key"] for w in demo.writes}) == attempts
    seats = [seat for w in demo.writes for seat in json.loads(w.content)["seatIds"]]
    assert len(set(seats)) == len(seats) == 2 * attempts
    if conflicts == 3:
        assert reply["code"] == "conflict" and not reply["cards"]
    else:
        assert reply["code"] == "held" and reply["cards"][0]["seatIds"] == ids


async def test_conflict_after_selecting_an_option_does_not_relax_filters(demo):
    await demo.send("查两张连座，预算240元", quantity=2, adjacent=True, budget_yuan="240")
    demo.failures = [httpx.Response(409, json={"code": "SEAT_UNAVAILABLE"})]
    result = await demo.send("帮我预留第1个方案", "reserve", option=1)
    assert result["code"] == "conflict" and not result["cards"]
    assert result["steps"] == ["hold_seats", "find_seat_options"]


async def test_unrelated_conflict_is_not_replanned(demo):
    demo.failures = [httpx.Response(409, json={"code": "HOLD_EXPIRED"})]
    with pytest.raises(BackendError, match="HOLD_EXPIRED"):
        await demo.send("请预留2张票", "reserve", quantity=2)
    assert len(demo.writes) == 1


async def test_orders_tickets_and_abandon_while_holding(demo):
    await demo.send("请预留2张票", "reserve", quantity=2)
    orders = await demo.send("查看订单", "orders")
    assert orders["cards"][0]["hold"] == HOLD
    assert "CNY 240.00" in orders["reply"] and "PAID" in orders["reply"]
    tickets = await demo.send("我的票", "tickets")
    assert "Starlight" in tickets["reply"] and "ISSUED" in tickets["reply"]
    assert all("PAID" not in str(data) and "ISSUED" not in str(data) for data in demo.contexts)
    result = await demo.send("取消预留", "release")
    assert result["code"] == "released" and not result["cards"]
    assert (await demo.send("取消预留", "release"))["code"] == "no_hold"
    assert demo.requests.count(("DELETE", "/holds/41")) == 1


async def test_deadline_and_decision_limits(demo, monkeypatch):
    monkeypatch.setattr("booking.flow.MAX_DECISIONS", 1)
    reply = await demo.send("请预留2张票", "reserve", quantity=2)
    assert reply["code"] == "limit" and reply["steps"] == ["search_events"]
    monkeypatch.setattr("booking.service.TURN_SECONDS", 0.01)

    async def slow(*_):
        await asyncio.sleep(5)

    demo.service.planner = slow
    with pytest.raises(TimeoutError):
        await demo.send("查询演出")
    assert not demo.writes
