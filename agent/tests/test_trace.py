import json
import sqlite3
import sys
from concurrent.futures import ThreadPoolExecutor

import pytest

from booking import trace
from booking.trace import Trace


def test_replay_is_ordered_private_and_read_only(tmp_path, monkeypatch, capsys):
    path = tmp_path / "runtime" / "booking.sqlite3"
    ledger = Trace(path)
    ledger.reserve("one")
    usage = {"input": 250, "output": 50, "cost": 0.000125}
    ledger.record(
        "one",
        "model",
        {"message": "personal text"},
        {"action": "search", "context": ["conversation history"]},
        120,
        usage,
    )
    ledger.record("two", "get_hold", {"hold_id": "12"}, {"status": "ACTIVE"}, 4)
    ledger.record("one", "search_events", {"keyword": "星河"}, [{"id": "42"}], 7)
    monkeypatch.setattr(trace, "DEFAULT_PATH", path)
    monkeypatch.setattr(sys, "argv", ["trace", "one"])
    before = path.read_bytes()
    trace.main()
    first, second = json.loads(capsys.readouterr().out)
    assert first == {
        "turn": "one",
        "name": "model",
        "args": {},
        "result": {"action": "search"},
        "ms": 120,
        **usage,
    }
    assert second["args"] == {"keyword": "星河"}
    assert second["result"] == [{"id": "42"}]
    assert second["input"] == second["output"] == second["cost"] == 0
    monkeypatch.setattr(sys, "argv", ["trace"])
    trace.main()
    assert json.loads(capsys.readouterr().out) == {
        "turns": ["one", "two"],
        "reserved_usd": 0.005,
        "calls": 1,
        "missing": 0,
        "estimated_usd": 0.000125,
        "input": 250,
        "output": 50,
    }
    assert path.read_bytes() == before
    assert b"personal text" not in before and b"conversation history" not in before


def test_sensitive_values_never_reach_sqlite(tmp_path):
    path = tmp_path / "test.db"
    ledger = Trace(path)
    data = {
        "headers": {"Authorization": "private header"},
        "accessToken": "private access",
        "ticketCode": "private code",
        "password": "private password",
        "description": "contact private@example.invalid",
        "labels": ["Basic private", "private00.private00.private00"],
        "id": "19",
    }
    ledger.record("one", "search_events", {"keyword": "private@example.invalid"}, [data], 10)
    assert b"private" not in path.read_bytes()
    [step] = ledger.replay("one")
    assert step["result"][0]["id"] == "19"
    assert step["args"]["keyword"] == "[redacted]"


def test_reservations_serialize_across_connections_and_survive_restart(tmp_path):
    path = tmp_path / "test.db"
    ledger = Trace(path)
    # Existing records must not be retroactively discounted after an upgrade.
    with sqlite3.connect(path) as db:
        db.executemany("INSERT INTO reservations VALUES (?)", [("legacy",)] * 249)
    assert ledger.summary()["reserved_usd"] == 4.98
    for _ in range(3):
        ledger.reserve("earlier")
    assert ledger.summary()["reserved_usd"] == 4.995

    def attempt(index):
        try:
            Trace(path).reserve(str(index))
            return True
        except RuntimeError:
            return False

    with ThreadPoolExecutor(max_workers=8) as pool:
        assert sum(pool.map(attempt, range(8))) == 1
    restarted = Trace(path)
    assert restarted.summary()["reserved_usd"] == 5
    assert restarted.summary()["estimated_usd"] == 0
    with pytest.raises(RuntimeError, match="budget"):
        restarted.reserve("later")
