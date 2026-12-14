"""Local turn replay and a shared, conservative model budget."""

import argparse
import json
import re
import sqlite3
from contextlib import closing
from pathlib import Path

DEFAULT_PATH = Path(__file__).resolve().parents[1] / "runtime" / "booking.sqlite3"
LIMIT_MILLS = 5000
CALL_MILLS = 5
LEGACY_MILLS = 20

PRIVATE_FIELD = re.compile(
    r"auth|cookie|token|password|secret|credential|email|phone|displayname|user|owner|ticketcode"
    r"|key$|prompt|message|context|history|content|instructions|transcript|text|reply|raw|headers"
    r"|address|conversation|profile|private|passwd|qr"
)
PRIVATE_TEXT = re.compile(
    r"[\w.+-]@[\w.-]|\b(?:bearer|basic)\s+\S+|\b[a-z]{2,3}[-_][\w-]{16,}"
    r"|\b[\w-]{8,}\.[\w-]{8,}\.[\w-]{8,}|\b(?:password|token|secret|key)\s*[:=]",
    re.IGNORECASE,
)


def _clean(value):
    if isinstance(value, dict):
        return {
            k: _clean(v)
            for k, v in value.items()
            if not PRIVATE_FIELD.search(k.lower().replace("_", "").replace("-", ""))
            and not PRIVATE_TEXT.search(k)
        }
    if isinstance(value, (list, tuple)):
        return [_clean(item) for item in value]
    if isinstance(value, str) and PRIVATE_TEXT.search(value):
        return "[redacted]"
    return value


class Trace:
    def __init__(self, path: str | Path = DEFAULT_PATH, *, read_only: bool = False):
        path = Path(path).resolve()
        self.uri = path.as_uri() + ("?mode=ro" if read_only else "?mode=rwc")
        if not read_only:
            path.parent.mkdir(parents=True, exist_ok=True)
            with closing(self._connect()) as db:
                db.executescript("""
                    CREATE TABLE IF NOT EXISTS reservations (turn TEXT NOT NULL);
                    CREATE TABLE IF NOT EXISTS request_charges (turn TEXT NOT NULL, mills INTEGER NOT NULL);
                    CREATE TABLE IF NOT EXISTS steps (
                        id INTEGER PRIMARY KEY, turn TEXT, name TEXT, args TEXT, result TEXT,
                        ms INTEGER, input INTEGER, output INTEGER, cost REAL
                    );
                    CREATE INDEX IF NOT EXISTS turn_steps ON steps(turn, id);
                """)

    def _connect(self):
        db = sqlite3.connect(self.uri, uri=True)
        db.row_factory = sqlite3.Row
        return db

    @staticmethod
    def _budget(db):
        # Keep existing reservations at their original price, including lost responses.
        legacy = db.execute("SELECT count(*) FROM reservations").fetchone()[0]
        if not db.execute("SELECT 1 FROM sqlite_master WHERE name='request_charges'").fetchone():
            return legacy, legacy * LEGACY_MILLS
        calls, mills = db.execute(
            "SELECT count(*), coalesce(sum(mills),0) FROM request_charges"
        ).fetchone()
        return legacy + calls, legacy * LEGACY_MILLS + mills

    def reserve(self, turn: str) -> None:
        # Serialize the check and insert across workers. A lost response still consumes a slot.
        with closing(self._connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            _, reserved = self._budget(db)
            if reserved + CALL_MILLS > LIMIT_MILLS:
                raise RuntimeError("Model budget exhausted")
            db.execute("INSERT INTO request_charges VALUES (?,?)", (_clean(turn), CALL_MILLS))

    def record(
        self, turn: str, name: str, args: dict, result: object, ms: int, usage: dict | None = None
    ) -> None:
        if name == "model":
            args = {}
            result = (
                {k: v for k, v in result.items() if k in ("action", "error")}
                if isinstance(result, dict)
                else None
            )
        usage = usage or {}
        with closing(self._connect()) as db, db:
            db.execute(
                "INSERT INTO steps(turn,name,args,result,ms,input,output,cost) VALUES (?,?,?,?,?,?,?,?)",
                (
                    _clean(turn),
                    _clean(name),
                    json.dumps(_clean(args)),
                    json.dumps(_clean(result)),
                    ms,
                    usage.get("input", 0),
                    usage.get("output", 0),
                    usage.get("cost", 0),
                ),
            )

    def replay(self, turn: str) -> list[dict]:
        with closing(self._connect()) as db:
            rows = db.execute(
                "SELECT turn,name,args,result,ms,input,output,cost FROM steps WHERE turn=? ORDER BY id",
                (turn,),
            )
            return [
                dict(row, args=json.loads(row["args"]), result=json.loads(row["result"]))
                for row in rows
            ]

    def summary(self) -> dict:
        with closing(self._connect()) as db:
            db.execute("BEGIN")
            count, reserved = self._budget(db)
            query = "SELECT turn FROM reservations UNION SELECT turn FROM steps"
            if db.execute("SELECT 1 FROM sqlite_master WHERE name='request_charges'").fetchone():
                query += " UNION SELECT turn FROM request_charges"
            turns = db.execute(query + " ORDER BY turn")
            inputs, outputs, cost, metered = db.execute(
                "SELECT sum(input),sum(output),sum(cost),count(*) FROM steps "
                "WHERE name='model' AND input > 0"
            ).fetchone()
            return {
                "turns": [row[0] for row in turns],
                "reserved_usd": reserved / 1000,
                "calls": count,
                "missing": max(0, count - metered),
                "estimated_usd": round(cost or 0, 10),
                "input": inputs or 0,
                "output": outputs or 0,
            }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("turn", nargs="?")
    args = parser.parse_args()
    if not DEFAULT_PATH.is_file():
        parser.exit(message="No recorded turns.\n")
    trace = Trace(DEFAULT_PATH, read_only=True)
    print(json.dumps(trace.replay(args.turn) if args.turn else trace.summary(), indent=2))


if __name__ == "__main__":
    main()
