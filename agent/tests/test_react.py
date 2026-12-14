"""Exercise the real model adapter with scripted HTTP responses and a local booking backend."""

import json
from uuid import uuid4

import httpx
import pytest
from test_flow import Demo, decision
from test_tools import EVENT, SESSION

from booking.model import ToolCall, decide


@pytest.fixture
def demo(tmp_path):
    return Demo(tmp_path / "react.db")


def script(monkeypatch, demo, *actions):
    demo.service.planner = decide
    requests = []
    monkeypatch.setenv("OPENAI_API_KEY", uuid4().hex)

    async def respond(self, url, *, content, headers):
        assert b"synthetic-session" not in content
        assert len(content) <= 16000
        action = actions[len(requests)]
        requests.append(json.loads(content))
        if isinstance(action, Exception):
            raise action
        if isinstance(action, ToolCall):
            message = action.exchange({})[0]
        else:
            message = {"role": "assistant", "content": action}
        return httpx.Response(
            200,
            json={
                "usage": {"prompt_tokens": 100, "completion_tokens": 10},
                "choices": [{"message": message}],
            },
        )

    monkeypatch.setattr(httpx.AsyncClient, "post", respond)
    return requests


def find(session="21"):
    return ToolCall(
        id=f"find_{session}", name="find_seat_options", arguments={"session_id": session}
    )


def offered(body):
    return [t["function"]["name"] for t in body.get("tools", [])]


async def test_help_then_live_recommendation_uses_observations_and_total_usage(demo, monkeypatch):
    reason = "这场是晚间演出，适合一个人去看。"
    bodies = script(monkeypatch, demo, decision("reserve", quantity=2), find(), reason)
    help_result = await demo.send("你能干什么？")
    assert help_result["code"] == "help" and "连座" in help_result["reply"]
    assert not help_result["steps"] and not bodies
    result = await demo.send("随便来一张")
    assert result["code"] == "options"
    assert result["steps"] == ["search_events", "find_seat_options"]
    assert len(result["cards"]) == 1
    [card] = result["cards"]
    assert len(card["seatIds"]) == 1 and not card["hold"] and not demo.writes
    assert all(text in result["reply"] for text in [reason, "Starlight", "120.00", "还没有预留"])
    assert result["usage"] == {
        "calls": 3,
        "missing": 0,
        "input": 300,
        "output": 30,
        "cost": 0.00036,
    }
    assert [offered(b) for b in bodies] == [["search_events"], ["find_seat_options"], []]
    assert [len(b["messages"]) for b in bodies] == [2, 4, 6]
    assert json.loads(bodies[0]["messages"][1]["content"])["history"][0]["user"] == "你能干什么？"
    assert EVENT["description"] not in str(bodies[0])
    obs = bodies[1]["messages"][-1]
    assert obs["role"] == "tool" and obs["tool_call_id"] == "call_1"
    assert json.loads(obs["content"])["sessions"][0]["description"] == EVENT["description"]
    final = bodies[2]["messages"][-1]
    assert final["tool_call_id"] == "find_21"
    assert json.loads(final["content"])["options"][0]["total_minor"] == card["totalAmountMinor"]
    assert card["optionId"] not in str(bodies)
    trace = demo.service.trace
    replay = trace.replay(result["turnId"])
    assert [s["name"] for s in replay] == [
        "model",
        "search_events",
        "model",
        "find_seat_options",
        "model",
    ]
    assert [s["cost"] for s in replay if s["name"] == "model"] == [0.00012] * 3
    assert trace.summary()["reserved_usd"] == 0.06
    assert trace.summary()["estimated_usd"] == 0.00036
    assert "随便来一张" not in str(replay)


async def test_model_selects_session_and_switches_only_after_empty_observation(demo, monkeypatch):
    def backend(req):
        path = req.url.path
        if path.endswith("/events/11/sessions"):
            return httpx.Response(200, json=[SESSION, dict(SESSION, id="22")])
        if path.endswith("/sessions/22/seats"):
            return httpx.Response(200, json=[])
        return demo.http(req)

    demo.service.transport = httpx.MockTransport(backend)
    bodies = script(
        monkeypatch,
        demo,
        decision(quantity=2, adjacent=True),
        find("22"),
        find(),
        "另一场还有连座。",
    )
    result = await demo.send("推荐两张连座")
    assert result["reply"] == "另一场还有连座。"
    assert result["steps"] == ["search_events", "find_seat_options", "find_seat_options"]
    assert json.loads(bodies[2]["messages"][-1]["content"]) == {"session_id": "22", "options": []}
    assert json.loads(bodies[2]["messages"][1]["content"])["candidates"] == ["21"]
    assert result["cards"][0]["sessionId"] == "21"
    assert not demo.writes


async def test_wrong_session_never_reaches_java(demo, monkeypatch):
    script(monkeypatch, demo, decision(), find("999"))
    assert (await demo.send("推荐一场"))["code"] == "invalid"
    assert all("seats" not in path for _, path in demo.requests)


async def test_shortcuts_work_without_a_model_key(demo, monkeypatch):
    demo.service.planner = decide
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    for message, code in (("What can you do?", "help"), ("Suggest one ticket", "options")):
        result = await demo.service.chat("synthetic-session", demo.chat, message, "en")
        assert result["code"] == code
        assert result["usage"]["calls"] == 0
    assert "Nothing is held" in result["reply"]
    assert len(result["cards"]) == 1 and not demo.writes


async def test_final_call_timeout_preserves_verified_options_and_partial_metering(
    demo, monkeypatch
):
    script(monkeypatch, demo, decision(), find(), httpx.ReadTimeout("timeout"))
    result = await demo.send("随便来一张")
    assert result["cards"] and "120.00" in result["reply"]
    assert result["usage"] == {
        "calls": 3,
        "missing": 1,
        "input": 200,
        "output": 20,
        "cost": 0.00024,
    }
    assert demo.service.trace.summary()["missing"] == 1


async def test_small_history_excludes_private_account_records(demo, monkeypatch):
    bodies = script(monkeypatch, demo, decision("orders"), *["可以，告诉我哪一天方便。"] * 8)
    assert (await demo.send("查我的订单"))["code"] == "orders"
    for i in range(8):
        assert (await demo.send(f"可以帮我找票吗 {i}"))["code"] == "reply"
    history = json.loads(bodies[-1]["messages"][1]["content"])["history"]
    assert [h["user"] for h in history] == [f"可以帮我找票吗 {i}" for i in range(1, 7)]
    assert "PAID" not in str(bodies) and "24000" not in str(bodies)


@pytest.mark.parametrize(
    "message",
    [
        "不要预留",
        "查询预留状态",
        "怎么预留",
        "do I have a hold?",
        "别帮我预留",
        "预留会扣钱吗？",
    ],
)
async def test_unrequested_hold_rejected_even_if_model_tries(demo, monkeypatch, message):
    await demo.send("选两张", quantity=2)
    bodies = script(monkeypatch, demo, decision("reserve", option=1))
    assert (await demo.send(message))["code"] == "invalid"
    assert "hold_seats" not in offered(bodies[0])
    assert not demo.writes


@pytest.mark.parametrize(
    "message",
    [
        "不想取消预留",
        "不用取消预留",
        "不要释放座位",
        "别放弃",
        "取消预留？",
        "cancel my order",
        "don't cancel my hold",
    ],
)
async def test_no_release_permission_on_ambiguous_or_negated_requests(demo, monkeypatch, message):
    await demo.send("预留两张", "reserve", quantity=2)
    bodies = script(monkeypatch, demo, decision("release"))
    assert (await demo.send(message))["code"] == "invalid"
    assert "release_hold" not in offered(bodies[0])
    assert not any(method == "DELETE" for method, _ in demo.requests)


@pytest.mark.parametrize("message", ["预留第 2 个方案", "预留第十个方案", "Hold option 11"])
async def test_model_may_not_substitute_a_different_option(demo, message):
    await demo.send("选两张", quantity=2)
    assert (await demo.send(message, "reserve", option=1))["code"] == "clarify"
    assert not demo.writes


async def test_sensitive_input_never_enters_model_history_or_traces(demo, monkeypatch):
    bodies = script(monkeypatch, demo, "可以帮你找票。")
    secret = uuid4().hex
    denied = await demo.send(f"Bearer {secret}")
    assert denied["code"] == "private"
    assert not bodies and not demo.service.trace.replay(denied["turnId"])
    await demo.send("在吗")
    assert secret not in str(bodies)
    assert not json.loads(bodies[0]["messages"][1]["content"])["history"]


async def test_new_budget_cannot_reuse_stale_proposal(demo, monkeypatch):
    await demo.send("选两张", quantity=2)
    bodies = script(monkeypatch, demo, decision("reserve", option=1))
    assert (await demo.send("帮我预留两张，预算改成50元"))["code"] == "invalid"
    assert "hold_seats" not in offered(bodies[0]) and not demo.writes


@pytest.mark.parametrize(
    "message", ["不要了，取消预留", "请释放我刚才预留的座位", "Release my hold"]
)
async def test_release_requires_current_hold_and_explicit_permission(demo, message):
    await demo.send("预留两张", "reserve", quantity=2)
    result = await demo.send(message, "release")
    assert result["code"] == "released"
    assert demo.requests.count(("DELETE", "/holds/41")) == 1


async def test_successful_write_uses_only_the_server_side_group(demo, monkeypatch):
    bodies = script(
        monkeypatch,
        demo,
        decision("reserve", quantity=2, adjacent=True, budget_yuan="240"),
        find(),
        decision("reserve", option=1),
    )
    result = await demo.send("请预留两张连座，预算240元")
    assert result["code"] == "held" and result["usage"]["calls"] == 3
    assert offered(bodies[-1]) == ["hold_seats"]
    assert all("hold_seats" not in offered(body) for body in bodies[:2])
    assert len(demo.writes) == 1
    assert json.loads(demo.writes[0].content) == {"sessionId": "21", "seatIds": ["31", "32"]}
    assert "Idempotency-Key" in demo.writes[0].headers
    assert "expiresAt" not in str(bodies) and "seatIds" not in str(bodies)
    assert not any(path.startswith(("/orders", "/payments")) for _, path in demo.requests)
