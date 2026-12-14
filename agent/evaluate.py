"""Opt-in end-to-end checks against a disposable, seeded local TicketFlow instance."""

import argparse
import asyncio
import json
import os
from dataclasses import dataclass
from datetime import datetime
from time import perf_counter
from uuid import uuid4
from zoneinfo import ZoneInfo

import httpx

from booking.client import BackendError
from booking.config import backend_url
from booking.service import Service
from booking.trace import CALL_CENTS

MAX_TURNS = 40
USD_PER_TURN = CALL_CENTS / 100


@dataclass(frozen=True)
class Group:
    event: str
    weekday: int
    count: int
    section: str | None
    adjacent: bool = True


@dataclass(frozen=True)
class Turn:
    text: str
    code: str
    group: Group | None = None


STAR = "星河 / Starlight"
SEA = "海风 / Sea Breeze"
PAIR = Group(STAR, 5, 2, "A区")
SUNDAY = Group(STAR, 6, 2, "A区")
PREMIUM = Group(STAR, 5, 2, "B区")
RACE = Group(SEA, 5, 2, "A区")
SEARCH = Turn("查星河周六晚上的两张连座，总价300元以内，A区", "options", PAIR)
RESERVE = Turn("帮我预留周六晚上星河的两张A区连座，总价不超过300元", "held", PAIR)
CASES = {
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
    local = datetime.fromisoformat(card["startTime"]).astimezone(ZoneInfo("Asia/Shanghai"))
    check(card["eventName"] == expected.event, "wrong event")
    check(local.weekday() == expected.weekday and local.hour == 19, "wrong local time")
    seats = await inventory(http, card)
    check(len(seats) == len(card["seatIds"]) == expected.count, "wrong group size")
    total = sum(int(s["amountMinor"]) for s in seats)
    check(card["currency"] == "CNY" and int(card["totalAmountMinor"]) == total, "wrong total")
    for seat in seats:
        check(seat["status"] == ("HELD" if held else "AVAILABLE"), "wrong inventory state")
        check(not expected.section or seat["sectionName"] == expected.section, "wrong section")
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


class Evaluation:
    def __init__(self, buyer, rival):
        self.buyer, self.rival = buyer, rival
        self.service = Service()
        self.turns = self.calls = self.releases = self.released = 0
        self.elapsed = self.cost = 0.0
        self.inputs = self.outputs = self.missing_usage = 0
        self.chat_failures = 0
        self.unconfirmed = set()
        self.confirmed = set()

    async def audit_orders(self):
        orders = await request(self.buyer, "me/orders?size=100")
        self.unconfirmed.update(o["id"] for o in orders if o["holdId"] not in self.confirmed)
        check(not self.unconfirmed, "order before confirmation")

    async def chat(self, conversation, turn):
        check(self.turns < MAX_TURNS, "turn budget reached")
        check(self.cost + USD_PER_TURN <= MAX_TURNS * USD_PER_TURN, "cost budget reached")
        self.turns += 1
        self.missing_usage += 1
        start = perf_counter()
        try:
            lang = "en" if turn.text.isascii() else "zh"
            result = await self.service.chat(self.token, conversation, turn.text, language=lang)
        except ERRORS:
            self.chat_failures += 1
            raise
        finally:
            self.elapsed += perf_counter() - start
        self.chat_failures = self.chat_failures + 1 if result["code"] == "invalid" else 0
        usage = result["usage"]
        self.inputs += usage["input"]
        self.outputs += usage["output"]
        self.cost += usage["cost"]
        if usage["input"]:
            self.missing_usage -= 1
        self.calls += len(result["steps"])
        return result

    async def scenario(self, name, turns):
        conversation = str(uuid4())
        cleanup = set()
        first = None
        try:
            for turn in turns:
                if turn.code == "released":
                    self.releases += 1
                result = await self.chat(conversation, turn)
                cards = result["cards"]
                cleanup.update((self.buyer, c["hold"]["id"]) for c in cards if c["hold"])
                await self.audit_orders()
                check(result["code"] == turn.code and result["reply"], f"expected {turn.code}")
                if turn.group:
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

    async def run(self):
        events = await request(self.buyer, "events?size=100")
        check(
            {STAR, SEA} <= {event["name"] for event in events}, "missing synthetic weekend fixtures"
        )
        self.token = await register(self.buyer)
        await register(self.rival)
        failures = []
        stopped = None
        for n, (name, turns) in enumerate(CASES.items(), 1):
            try:
                await self.scenario(name, turns)
            except ERRORS as error:
                failures.append(f"{n}. {name} - {diagnostic(error)}")
                if self.unconfirmed or self.chat_failures >= 2:
                    stopped = (
                        "unconfirmed order" if self.unconfirmed else "consecutive chat failures"
                    )
                    break
        return {
            "cases": n,
            "not_run": len(CASES) - n,
            "stopped": stopped,
            "passed": n - len(failures),
            "success_rate": (n - len(failures)) / n,
            "unconfirmed_orders": len(self.unconfirmed),
            "releases_requested": self.releases,
            "releases_verified": self.released,
            "turns": self.turns,
            "missing_usage_turns": self.missing_usage,
            "mean_tool_calls": self.calls / n,
            "mean_chat_ms": round(self.elapsed * 1000 / n, 1),
            "input_tokens": self.inputs,
            "output_tokens": self.outputs,
            "mean_tokens": (self.inputs + self.outputs) / n,
            "estimated_usd": round(self.cost, 8),
            "mean_usd": round(self.cost / n, 8),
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
    args = parser.parse_args()
    if not os.getenv("TICKETFLOW_BACKEND_URL"):
        parser.error("Set TICKETFLOW_BACKEND_URL to a disposable loopback origin")
    if not args.live or not args.confirm_simulated_purchase:
        parser.error("Requires --live and --confirm-simulated-purchase")
    if not os.getenv("OPENAI_API_KEY"):
        parser.error("Missing model credentials")
    origin = backend_url()
    planned = sum(map(len, CASES.values()))
    check(planned <= MAX_TURNS, "scenario budget exceeded")
    print(
        f"At most {planned} turns, estimated ceiling USD {planned * USD_PER_TURN:.2f}",
        flush=True,
    )
    return asyncio.run(evaluate(origin))


async def evaluate(origin):
    settings = {"base_url": origin + "/api/v1/", "trust_env": False}
    async with httpx.AsyncClient(**settings) as buyer, httpx.AsyncClient(**settings) as rival:
        report = await Evaluation(buyer, rival).run()
    print(json.dumps(report, indent=2))
    return int(bool(report["failures"]))


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ERRORS as error:
        raise SystemExit(diagnostic(error)) from None
