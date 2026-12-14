"""Exercise paid-run accounting without opening a network connection."""

from unittest.mock import AsyncMock

import pytest

import evaluate
from booking.trace import Trace

CARD = {
    "sessionId": "1",
    "seatIds": ["3"],
    "totalAmountMinor": "9800",
    "currency": "CNY",
    "hold": None,
}
SEAT = {
    "id": "3",
    "amountMinor": "9800",
    "status": "AVAILABLE",
    "sectionId": "2",
    "rowLabel": "A",
    "blockKey": "left",
    "positionInRow": 3,
}
HELP = evaluate.CASES["capabilities"][0]
OPTIONS = {
    "reply": "Available",
    "code": "options",
    "cards": [CARD],
    "steps": ["search_events", "find_seat_options"],
    "usage": {"calls": 3, "missing": 0, "input": 120, "output": 30, "cost": 0.001},
}


@pytest.fixture
def runner(tmp_path, monkeypatch):
    async def read(http, path):
        return {
            "events?size=100": [{"name": evaluate.STAR}, {"name": evaluate.SEA}],
            "me/orders?size=100": [],
            "sessions/1/seats": [SEAT],
        }[path]

    monkeypatch.setattr(evaluate, "request", read)
    monkeypatch.setattr(evaluate, "register", AsyncMock(return_value="synthetic"))
    ledger = evaluate.EvaluationTrace(tmp_path / "evaluate.db")
    evaluation = evaluate.Evaluation(None, None, trace=ledger)
    evaluation.service.chat = AsyncMock()
    return evaluation


async def test_reports_partial_usage_and_ignores_other_workers(runner, monkeypatch, tmp_path):
    other = Trace(tmp_path / "evaluate.db")

    async def chat(token, conversation, message, language):
        if message == HELP.text:
            runner.trace.reserve("help")
            return {
                "code": "help",
                "reply": "I can find seats.",
                "steps": [],
                "cards": [],
                "usage": {"calls": 1, "missing": 0, "input": 20, "output": 5, "cost": 0.0001},
            }
        if message == evaluate.ANY_SEAT.text:
            for _ in range(3):
                runner.trace.reserve("any")
            return OPTIONS
        runner.trace.reserve("interrupted")
        usage = {"input": 70, "output": 10, "cost": 0.0005}
        runner.trace.record("interrupted", "model", {}, {}, 20, usage)
        runner.trace.record("interrupted", "search_events", {}, [], 5)
        runner.trace.reserve("interrupted")
        other.reserve("another")
        other.record("another", "model", {}, {}, 20, usage)
        raise TimeoutError

    runner.service.chat.side_effect = chat
    subset = {k: evaluate.CASES[k] for k in ("capabilities", "any seat", "checkout")}
    monkeypatch.setattr(evaluate, "CASES", subset)
    report = await runner.run()
    assert report["passed"] == 2
    assert report["failed"] == 1
    assert report["failures"] == ["3. checkout - TimeoutError"]
    assert report["tool_calls"] == 3
    assert report["model_calls"] == 6
    assert report["missing_usage_calls"] == 1
    assert (report["input_tokens"], report["output_tokens"]) == (210, 45)
    assert report["reserved_usd"] == 0.03
    assert report["estimated_usd"] == 0.0016
    assert report["unconfirmed_orders"] == 0


async def test_preflight_checks_entire_next_scenario_before_starting(runner, monkeypatch):
    monkeypatch.setattr(evaluate, "CASES", {"one": [HELP], "pair": [HELP, HELP]})
    monkeypatch.setattr(evaluate, "LIMIT_MILLS", 2 * evaluate.MAX_DECISIONS * evaluate.CALL_MILLS)
    runner.trace.reserve("prior")
    runner.service.chat.return_value = {
        "code": "help",
        "reply": "Find seats",
        "cards": [],
        "steps": [],
        "usage": {"calls": 1, "missing": 1, "input": 0, "output": 0, "cost": 0},
    }
    report = await runner.run()
    assert report["not_run"] == report["passed"] == report["missing_usage_calls"] == 1
    assert report["stopped"] == "insufficient budget for next scenario"
    runner.service.chat.assert_awaited_once()


async def test_exhausted_budget_stops_before_registration(runner, monkeypatch):
    monkeypatch.setattr(evaluate, "LIMIT_MILLS", evaluate.MAX_DECISIONS * evaluate.CALL_MILLS)
    runner.trace.reserve("prior")
    with pytest.raises(evaluate.Failure, match="insufficient budget"):
        await runner.run()
    evaluate.register.assert_not_awaited()
    runner.service.chat.assert_not_awaited()


@pytest.mark.parametrize(
    "changes",
    [
        {"steps": ["find_seat_options"]},
        {"steps": ["search_events", "find_seat_options", "hold_seats"]},
        {"cards": [dict(CARD, seatIds=["9"])]},
        {"cards": [dict(CARD, totalAmountMinor="1")]},
    ],
)
async def test_any_seat_requires_read_only_queries_and_real_inventory(runner, monkeypatch, changes):
    monkeypatch.setattr(evaluate, "CASES", {"any seat": [evaluate.ANY_SEAT]})
    runner.service.chat.return_value = OPTIONS | changes
    report = await runner.run()
    assert report["passed"] == 0
    assert len(report["failures"]) == 1
