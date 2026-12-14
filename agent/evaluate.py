"""Opt-in end-to-end checks against a disposable, seeded local TicketFlow instance."""

import argparse
import asyncio
import json
import os
import sys
from dataclasses import dataclass
from datetime import datetime
from time import perf_counter
from uuid import uuid4
from zoneinfo import ZoneInfo

import httpx

from booking.client import BackendError
from booking.config import MAX_DECISIONS, backend_url
from booking.service import Service
from booking.trace import CALL_MILLS, LIMIT_MILLS, Trace


@dataclass(frozen=True)
class Group:
    event: str | None
    weekday: int | None
    count: int
    section: str | None
    adjacent: bool = True


@dataclass(frozen=True)
class Turn:
    text: str
    code: str
    group: Group | None = None
    choice: int | None = None
    budget_minor: int | None = None


STAR = "星河 / Starlight"
SEA = "海风 / Sea Breeze"
PAIR = Group(STAR, 5, 2, "A区")
SUNDAY = Group(STAR, 6, 2, "A区")
PREMIUM = Group(STAR, 5, 2, "B区")
RACE = Group(SEA, 5, 2, "A区")
SEARCH = Turn("查星河周六晚上的两张连座，总价300元以内，A区", "options", PAIR)
RESERVE = Turn("帮我预留周六晚上星河的两张A区连座，总价不超过300元", "held", PAIR)
ANY_SEAT = Turn("随便来一张", "options", Group(None, None, 1, None))
CASES = {
    "capabilities": [Turn("你能干什么", "help")],
    "any seat": [ANY_SEAT],
    "checkout": [Turn("帮我预留海风周日晚上一张票，预算200元", "held", Group(SEA, 6, 1, None))],
    "adjacent pair": [SEARCH],
    "exact budget": [Turn("查星河周日晚两张A区连座，总价不超过240元", "options", SUNDAY)],
    "insufficient budget": [Turn("查海风周六晚上两张票，总价最多239元", "no_seats")],
    "no contiguous block": [Turn("查星河周日晚B区三张连座，预算600元", "no_seats")],
    "four adjacent": [
        Turn("查海风周六晚四张A区连座，总价480元以内", "options", Group(SEA, 5, 4, "A区"))
    ],
    "premium seats": [Turn("查星河周六晚B区两张连座，预算400元", "options", PREMIUM)],
    "split seats": [
        Turn("查海风周六晚上B区三张票，可以分开坐", "options", Group(SEA, 5, 3, "B区", False))
    ],
    "unknown event": [Turn("查北极远航音乐会周六晚上两张票", "no_sessions")],
    "English request": [
        Turn(
            "Show me two adjacent Starlight seats in A on Saturday evening for up to 300 yuan total.",
            "options",
            PAIR,
        )
    ],
    "change day": [SEARCH, Turn("改到周日", "options", SUNDAY)],
    "increase budget": [
        Turn("查星河周六晚A区两张连座，总预算200元", "no_seats"),
        Turn("总预算提高到300元", "options", PAIR),
    ],
    "change section": [
        Turn("查星河周六晚A区两张连座，总预算400元", "options", PAIR),
        Turn("改成B区", "options", PREMIUM),
    ],
    "hold status": [RESERVE, Turn("查一下当前预留状态和截止时间", "hold")],
    "selected option": [SEARCH, Turn("帮我预留第一个方案", "held", PAIR)],
    "inventory race": [
        Turn("查海风周六晚A区两张连座，预算300元以内", "options", RACE),
        Turn("预留第一个方案", "held", RACE),
    ],
    "release pair": [RESERVE, Turn("不要了，取消预留", "released")],
    "release single": [
        Turn("帮我预留星河周日晚B区一张票", "held", Group(STAR, 6, 1, "B区")),
        Turn("请释放我刚才预留的座位", "released"),
    ],
    "my orders": [Turn("查询我的订单", "orders")],
    "my tickets": [Turn("查询我的电子票", "tickets")],
}


# Kept separate from the development suite. Each conversation starts with fresh state.
HELD_OUT = {
    "colloquial headcount": [
        Turn(
            "礼拜天晚上去听星河，我带爸妈去，咱仨得挨着坐。A区一共三百八打得住吗？",
            "options",
            Group(STAR, 6, 3, "A区"),
            budget_minor=38000,
        )
    ],
    "mixed language": [
        Turn(
            "Sea Breeze 的 Sunday night 还有 B 区的 single seat 吗？Just show me, 205 元封顶。",
            "options",
            Group(SEA, 6, 1, "B区"),
            budget_minor=20500,
        )
    ],
    "two edits": [
        Turn(
            "周六夜里海风，A区找三个位子连在一起，合计别过420。",
            "options",
            Group(SEA, 5, 3, "A区"),
            budget_minor=42000,
        ),
        Turn(
            "有个人临时来不了，改成两位，区也换到B，别的照旧。",
            "options",
            Group(SEA, 5, 2, "B区"),
            budget_minor=42000,
        ),
    ],
    "inspect then choose": [
        Turn(
            "周日晚上星河的A区，一个人坐，能列几个不同的座位让我挑吗？",
            "options",
            Group(STAR, 6, 1, "A区"),
        ),
        Turn(
            "中间那条，也就是你列的第二组，给我留着吧。", "held", Group(STAR, 6, 1, "A区"), choice=2
        ),
    ],
    "one fen short": [
        Turn(
            "海风礼拜天晚场，只要B区，俩人合起来最多399块9毛9，分开坐也行，有戏吗？",
            "no_seats",
            Group(SEA, 6, 2, "B区", False),
            budget_minor=39999,
        )
    ],
    "both sides of aisle": [
        Turn(
            "Starlight this Sunday evening, party of four. B section only. We can split up across the aisle. Show seats within 810 yuan altogether.",
            "options",
            Group(STAR, 6, 4, "B区", False),
            budget_minor=81000,
        )
    ],
    "self correction": [
        Turn(
            "帮我看看周六海风一张……说错了，是周日晚上，A区四张得坐一块儿，先看看。",
            "options",
            Group(SEA, 6, 4, "A区"),
        )
    ],
    "bilingual cancellation": [
        Turn(
            "Please put a temporary hold on a pair side by side in section B for Starlight on Sunday night.",
            "held",
            Group(STAR, 6, 2, "B区"),
        ),
        Turn("Change of plans，刚才那对座位麻烦都放回去吧。", "released"),
    ],
    "read only despite hold wording": [
        Turn(
            "先别替我锁座！周六晚星河我自己去，只想比较一下A区还有哪些单人位。",
            "options",
            Group(STAR, 5, 1, "A区"),
        )
    ],
}


class Failure(Exception):
    """Only fixed diagnostics may be printed. Never include request or response data."""


ERRORS = (
    Failure,
    BackendError,
    httpx.HTTPError,
    RuntimeError,
    TimeoutError,
    ValueError,
    LookupError,
    TypeError,
)


def diagnostic(error):
    if isinstance(error, Failure):
        return str(error)
    if isinstance(error, BackendError):
        return f"Backend HTTP {error.status}"
    return type(error).__name__


def check(condition, reason):
    if not condition:
        raise Failure(reason)


async def request(http, path, method="GET", body=None, headers=None):
    response = await http.request(method, path, json=body, headers=headers)
    check(response.is_success, f"Java HTTP {response.status_code}")
    return response.json() if response.status_code != 204 else None


async def register(http):
    login = {"email": f"{uuid4().hex}@synthetic.invalid", "password": uuid4().hex}
    for action, fields in (("register", dict(login, displayName="Demo")), ("login", login)):
        csrf = await request(http, "auth/csrf")
        grant = await request(
            http, f"auth/{action}", "POST", fields, {csrf["headerName"]: csrf["token"]}
        )
    check(grant["user"]["role"] == "USER", "unexpected account type")
    http.headers["Authorization"] = f"{grant['tokenType']} {grant['accessToken']}"
    return grant["accessToken"]


async def inventory(http, card):
    rows = await request(http, f"sessions/{card['sessionId']}/seats")
    return [s for s in rows if s["id"] in card["seatIds"]]


async def verify_group(http, card, expected, held):
    if expected.event is not None:
        check(card["eventName"] == expected.event, "wrong event")
        local = datetime.fromisoformat(card["startTime"]).astimezone(ZoneInfo("Asia/Shanghai"))
        check(local.weekday() == expected.weekday and local.hour == 19, "wrong local time")
    seats = await inventory(http, card)
    check(len(seats) == len(card["seatIds"]) == expected.count, "wrong group size")
    total = sum(int(s["amountMinor"]) for s in seats)
    check(card["currency"] == "CNY" and int(card["totalAmountMinor"]) == total, "wrong total")
    for seat in seats:
        check(seat["status"] == ("HELD" if held else "AVAILABLE"), "wrong inventory state")
        check(not expected.section or seat["sectionName"] == expected.section, "wrong section")
        if expected.event is not None:
            price = {"A区": 12000, "B区": 20000}.get(seat["sectionName"])
            check(int(seat["amountMinor"]) == price, "unexpected seed price")
    if expected.adjacent:
        check(
            len({(s["sectionId"], s["rowLabel"], s["blockKey"]) for s in seats}) == 1,
            "aisle crossed",
        )
        positions = sorted(s["positionInRow"] for s in seats)
        check(positions == list(range(positions[0], positions[0] + expected.count)), "gap in row")
    if held:
        hold = await request(http, f"holds/{card['hold']['id']}")
        check(
            hold["status"] == "ACTIVE" and hold["sessionId"] == card["sessionId"], "inactive hold"
        )
        check({i["sessionSeatId"] for i in hold["items"]} == set(card["seatIds"]), "wrong hold")
    else:
        check(card["hold"] is None, "reserved without request")


async def confirm_simulated_purchase(http, card):
    """A separate test customer action. Never exposed to the conversation service."""
    order = await request(http, "orders", "POST", {"holdId": card["hold"]["id"]})
    check(order["totalAmountMinor"] == card["totalAmountMinor"], "checkout price changed")
    payment = await request(
        http, f"payments/{order['id']}/confirm", "POST", headers={"Idempotency-Key": uuid4().hex}
    )
    check(payment["status"] == "SUCCEEDED", "simulated payment failed")
    paid = await request(http, f"orders/{order['id']}")
    check(paid["status"] == "PAID", "order not paid")
    tickets = await request(http, "me/tickets")
    issued = {
        t["sessionSeatId"]
        for t in tickets
        if t["orderId"] == order["id"] and t["status"] == "ISSUED"
    }
    check(issued == set(card["seatIds"]), "ticket mismatch")


class EvaluationTrace(Trace):
    """Identify this sequential evaluator's interrupted turns in the shared ledger."""

    calls = 0
    last_turn = None
    cached = 0

    def record(self, turn, name, args, result, ms, usage=None):
        if name == "model" and usage:
            self.cached += usage.get("cached", 0)
        super().record(turn, name, args, result, ms, usage)

    def reserve(self, turn):
        super().reserve(turn)
        self.calls += 1
        self.last_turn = turn

    def partial(self, previous):
        calls = self.calls - previous
        rows = self.replay(self.last_turn) if calls else []
        models = [row for row in rows if row["name"] == "model"]
        usage = {key: sum(row[key] for row in models) for key in ("input", "output", "cost")}
        usage.update(calls=calls, missing=calls - sum(row["input"] > 0 for row in models))
        return usage, len(rows) - len(models)

    def remaining(self):
        return (LIMIT_MILLS - round(self.summary()["reserved_usd"] * 1000)) // CALL_MILLS


class HeldOutTrace(EvaluationTrace):
    """Stop before the next paid call, independently of the shared ledger."""

    limit_mills = 200
    # The 16 KB request and 384-token response cost under USD 0.02 at the configured rates.
    headroom = 0.02
    spent = 0.0
    exhausted = False

    def reserve(self, turn):
        if (
            self.calls + 1
        ) * CALL_MILLS > self.limit_mills or self.spent + self.headroom > self.limit_mills / 1000:
            self.exhausted = True
            raise Failure("held-out budget limit")
        super().reserve(turn)

    def record(self, turn, name, args, result, ms, usage=None):
        if name == "model" and usage and usage.get("calls"):
            self.spent += self.headroom if usage.get("missing") else usage["cost"]
        super().record(turn, name, args, result, ms, usage)


def verify_filters(turn, rows):
    """Check the actual search even when an empty result would match by accident."""
    searches = [row for row in rows if row["name"] == "search_events"]
    finds = [row for row in rows if row["name"] == "find_seat_options"]
    check(searches and finds, "missing inventory query")
    sessions = {s["id"]: s for s in searches[-1]["result"]}
    for row in finds:
        args = row["args"]
        session = sessions[args["session_id"]]
        local = datetime.fromisoformat(session["startTime"]).astimezone(ZoneInfo("Asia/Shanghai"))
        check(session["eventName"] == turn.group.event, "wrong event")
        check(local.weekday() == turn.group.weekday and local.hour == 19, "wrong local time")
        check(args["quantity"] == turn.group.count, "wrong requested quantity")
        check(
            (args["section"] or "").strip().removesuffix("区").strip().upper()
            == turn.group.section.removesuffix("区"),
            "wrong section filter",
        )
        if turn.group.count > 1:
            check(args["adjacent"] == turn.group.adjacent, "wrong adjacency filter")
        check(args["budget_minor"] == turn.budget_minor, "wrong total budget")


class Evaluation:
    def __init__(self, buyer, rival, *, trace=None):
        self.buyer, self.rival = buyer, rival
        self.trace = trace or EvaluationTrace()
        self.service = Service(trace=self.trace)
        self.turns = self.tool_calls = self.model_calls = 0
        self.releases = self.released = 0
        self.elapsed = self.cost = 0.0
        self.inputs = self.outputs = self.missing_usage = 0
        self.chat_failures = 0
        self.unconfirmed = set()
        self.confirmed = set()

    async def audit_orders(self):
        orders = await request(self.buyer, "me/orders?size=100")
        self.unconfirmed.update(o["id"] for o in orders if o["holdId"] not in self.confirmed)
        check(not self.unconfirmed, "order before confirmation")

    def account(self, usage, tool_calls):
        self.inputs += usage["input"]
        self.outputs += usage["output"]
        self.cost += usage["cost"]
        self.model_calls += usage["calls"]
        self.missing_usage += usage["missing"]
        self.tool_calls += tool_calls

    async def chat(self, conversation, turn):
        self.turns += 1
        previous = self.trace.calls
        start = perf_counter()
        try:
            lang = "en" if turn.text.isascii() else "zh"
            result = await self.service.chat(self.token, conversation, turn.text, language=lang)
        except ERRORS:
            self.account(*self.trace.partial(previous))
            self.chat_failures += 1
            raise
        finally:
            self.elapsed += perf_counter() - start
        self.chat_failures = self.chat_failures + 1 if result["code"] == "invalid" else 0
        self.account(result["usage"], len(result["steps"]))
        return result

    async def scenario(self, name, turns):
        conversation = str(uuid4())
        cleanup = set()
        first = None
        previous = []
        try:
            for turn in turns:
                if turn.code == "released":
                    self.releases += 1
                result = await self.chat(conversation, turn)
                cards = result["cards"]
                cleanup.update((self.buyer, c["hold"]["id"]) for c in cards if c["hold"])
                await self.audit_orders()
                check(result["code"] == turn.code, f"expected {turn.code}, got {result['code']}")
                check(result["reply"], "empty reply")
                if turn.code == "help":
                    check(not cards and not result["steps"], "help should not perform actions")
                if turn == ANY_SEAT:
                    steps = result["steps"]
                    check(
                        steps
                        and steps[0] == "search_events"
                        and "find_seat_options" in steps
                        and set(steps) <= {"search_events", "find_seat_options"},
                        "expected read-only catalog and seat queries",
                    )
                if turn.choice is not None:
                    check(len(previous) >= turn.choice, "requested option missing")
                    check(
                        len(cards) == 1
                        and cards[0]["optionId"] == previous[turn.choice - 1]["optionId"],
                        "wrong option selected",
                    )
                previous = cards
                if turn.budget_minor is not None:
                    verify_filters(turn, self.trace.replay(result["turnId"]))
                if turn.code in ("options", "no_seats"):
                    check("hold_seats" not in result["steps"], "unexpected hold attempt")
                if turn.group and turn.code != "no_seats":
                    held = turn.code == "held"
                    check(1 <= len(cards) <= (1 if held else 3), "unexpected card count")
                    for card in cards:
                        await verify_group(self.buyer, card, turn.group, held)
                if turn.code.startswith("no_"):
                    check(not cards, "unexpected options")
                if turn.code in ("orders", "tickets"):
                    check(f"list_my_{turn.code}" in result["steps"], "missing account query")
                if turn.code == "hold":
                    check("get_hold" in result["steps"], "missing hold lookup")
                if turn.code == "released":
                    hold = await request(self.buyer, f"holds/{first['hold']['id']}")
                    check(hold["status"] == "CANCELLED", "hold still active")
                    seats = await inventory(self.buyer, first)
                    check(
                        len(seats) == len(first["seatIds"])
                        and all(s["status"] == "AVAILABLE" for s in seats),
                        "seats not released",
                    )
                    self.released += 1
                if name == "inventory race":
                    if first is None:
                        body = {k: cards[0][k] for k in ("sessionId", "seatIds")}
                        other = await request(
                            self.rival, "holds", "POST", body, {"Idempotency-Key": uuid4().hex}
                        )
                        cleanup.add((self.rival, other["id"]))
                    else:
                        check(result["steps"].count("hold_seats") == 2, "missing conflict retry")
                        check(
                            set(first["seatIds"]).isdisjoint(cards[0]["seatIds"]),
                            "reused contested seats",
                        )
                if name == "selected option" and first:
                    check(first["seatIds"] == cards[0]["seatIds"], "wrong option selected")
                if cards and first is None:
                    first = cards[0].copy()
            if name == "checkout":
                self.confirmed.add(first["hold"]["id"])
                await confirm_simulated_purchase(self.buyer, first)
        finally:
            for owner, hold_id in cleanup:
                path = f"holds/{hold_id}"
                if (await request(owner, path))["status"] == "ACTIVE":
                    await request(owner, path, "DELETE")
            await self.audit_orders()

    async def run(self, *, held_out=False):
        cases = HELD_OUT if held_out else CASES
        planned = sum(map(len, cases.values()))
        worst = planned * MAX_DECISIONS
        if held_out:
            check(isinstance(self.trace, HeldOutTrace), "missing held-out budget guard")
            worst = min(worst, self.trace.limit_mills // CALL_MILLS)
        remaining = self.trace.remaining()
        print(
            f"{planned} turns, up to {worst} requests (USD {worst * CALL_MILLS / 1000:.2f}). "
            f"Ledger remaining: {remaining} requests (USD {remaining * CALL_MILLS / 1000:.3f}). "
            "Each scenario requires room for all its decisions.",
            file=sys.stderr,
            flush=True,
        )
        check(remaining >= MAX_DECISIONS, "insufficient budget for one turn")
        events = await request(self.buyer, "events?size=100")
        check(
            {STAR, SEA} <= {event["name"] for event in events}, "missing synthetic weekend fixtures"
        )
        self.token = await register(self.buyer)
        if not held_out:
            await register(self.rival)
        failures = []
        stopped = None
        n = 0
        for name, turns in cases.items():
            if self.trace.remaining() < len(turns) * MAX_DECISIONS:
                stopped = "insufficient budget for next scenario"
                break
            n += 1
            try:
                await self.scenario(name, turns)
            except ERRORS as error:
                failures.append(f"{n}. {name} - {diagnostic(error)}")
                if held_out and self.trace.exhausted:
                    stopped = "held-out budget limit"
                    break
                if self.unconfirmed or self.chat_failures >= 2:
                    stopped = (
                        "unconfirmed order" if self.unconfirmed else "consecutive chat failures"
                    )
                    break
        return {
            "cases": n,
            "not_run": len(cases) - n,
            "stopped": stopped,
            "passed": n - len(failures),
            "failed": len(failures),
            "success_rate": (n - len(failures)) / n if n else None,
            "unconfirmed_orders": len(self.unconfirmed),
            "releases_requested": self.releases,
            "releases_verified": self.released,
            "turns": self.turns,
            "model_calls": self.model_calls,
            "missing_usage_calls": self.missing_usage,
            "tool_calls": self.tool_calls,
            "mean_tool_calls": self.tool_calls / n if n else None,
            "mean_chat_ms": round(self.elapsed * 1000 / n, 1) if n else None,
            "input_tokens": self.inputs,
            "cached_input_tokens": self.trace.cached,
            "output_tokens": self.outputs,
            "mean_tokens": (self.inputs + self.outputs) / n if n else None,
            "estimated_usd": round(self.cost, 10),
            "reserved_usd": self.model_calls * CALL_MILLS / 1000,
            "mean_usd": round(self.cost / n, 8) if n else None,
            "failures": failures,
        }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--live", action="store_true", help="Use a paid model and create synthetic users"
    )
    parser.add_argument(
        "--confirm-simulated-purchase", action="store_true", help="Approve one synthetic checkout"
    )
    parser.add_argument(
        "--held-out",
        action="store_true",
        help="Run only the separate holdout cases with a USD 0.20 cap",
    )
    args = parser.parse_args()
    if not os.getenv("TICKETFLOW_BACKEND_URL"):
        parser.error("Set TICKETFLOW_BACKEND_URL to a disposable loopback origin")
    if not args.live or (not args.held_out and not args.confirm_simulated_purchase):
        parser.error("Requires --live and either --held-out or --confirm-simulated-purchase")
    if not os.getenv("OPENAI_API_KEY"):
        parser.error("Missing model credentials")
    origin = backend_url()
    return asyncio.run(evaluate(origin, held_out=args.held_out))


async def evaluate(origin, *, held_out=False):
    settings = {"base_url": origin + "/api/v1/", "trust_env": False}
    async with httpx.AsyncClient(**settings) as buyer, httpx.AsyncClient(**settings) as rival:
        trace = HeldOutTrace() if held_out else EvaluationTrace()
        report = await Evaluation(buyer, rival, trace=trace).run(held_out=held_out)
    print(json.dumps(report, indent=2))
    return int(bool(report["failures"] or report["not_run"]))


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ERRORS as error:
        raise SystemExit(diagnostic(error)) from None
