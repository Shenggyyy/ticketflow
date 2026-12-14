"""A single inference selects the goal. The graph chooses each allowed next tool
from validated preferences and the previous tool's actual result.
"""

import asyncio
from dataclasses import dataclass, field
from datetime import datetime
from hashlib import sha256
from time import monotonic
from typing import TypedDict
from uuid import uuid4

from langgraph.graph import END, START, StateGraph

from .client import BackendError
from .config import MAX_DECISIONS
from .model import Decision, Needs, context, decide
from .tools import Search, Selection, Tools
from .trace import Trace


@dataclass
class Conversation:
    needs: Needs = field(default_factory=Needs)
    cards: dict[str, dict] = field(default_factory=dict)
    sessions: dict[str, dict] = field(default_factory=dict)
    pending: str | None = None
    original: bytes | None = None
    lock: asyncio.Lock = field(default_factory=asyncio.Lock)
    used: float = field(default_factory=monotonic)

    @property
    def active(self):
        return next((c["hold"] for c in self.cards.values() if c["hold"]), None)


class State(TypedDict, total=False):
    count: int
    name: str
    args: dict
    result: object
    code: str


def call(name, **args):
    return {"name": name, "args": args}


def finish(code: str):
    return {"name": "", "code": code}


def check_snapshot(hold, card):
    try:
        items = hold["items"]
        valid = (
            hold["id"].isdecimal()
            and hold["sessionId"] == card["sessionId"]
            and hold["status"] in {"ACTIVE", "EXPIRED", "CANCELLED", "CONVERTED"}
            and all(datetime.fromisoformat(hold[key]).tzinfo for key in ("serverTime", "expiresAt"))
            and sorted(i["sessionSeatId"] for i in items) == sorted(card["seatIds"])
            and all(i["currency"] == card["currency"] for i in items)
            and sum(int(i["unitAmountMinor"]) for i in items) == int(card["totalAmountMinor"])
        )
    except (AttributeError, KeyError, TypeError, ValueError):
        valid = False
    if not valid:
        raise BackendError(502, "INVALID_RESPONSE")


class Turn:
    def __init__(
        self, chat: Conversation, tools: Tools, trace: Trace, planner=decide, progress=None
    ):
        self.chat = chat
        self.tools = tools
        self.tools.sessions = chat.sessions.copy()
        self.tools.cards = chat.cards.copy()
        self.trace = trace
        self.planner = planner
        self.progress = progress
        self.id = uuid4().hex
        self.steps = []
        self.replans = 0
        self.usage = {"input": 0, "output": 0, "cost": 0.0}

    async def interpret(self, message: str) -> Decision:
        data = context(
            message, self.chat.needs, list(self.chat.sessions.values()), bool(self.chat.active)
        )
        start = monotonic()
        result = {"error": "MODEL_FAILURE"}
        try:
            decision = await self.planner(data, self.id, self.trace, self.usage)
            result = {"action": decision.action}
            return decision
        finally:
            self.trace.record(
                self.id, "model", {}, result, round(1000 * (monotonic() - start)), self.usage
            )

    def first(self):
        action = self.decision.action
        chat = self.chat
        if action in ("orders", "tickets"):
            if chat.active:
                return call("get_hold", hold_id=chat.active["id"])
            return call(f"list_my_{action}")
        if chat.pending:
            # No new selection while a previous write has an unknown outcome.
            original_number = list(chat.cards).index(chat.pending) + 1
            if (
                action == "reserve"
                and self.decision.apply(chat.needs) == chat.needs
                and (self.retry or chat.original == self.fingerprint)
                and self.decision.option in (None, original_number)
            ):
                return call("hold_seats", option_id=chat.pending)
            return finish("unknown")
        if chat.active:
            if action == "release":
                return call("release_hold", hold_id=chat.active["id"])
            return call("get_hold", hold_id=chat.active["id"])
        if action in ("release", "status"):
            return finish("no_hold")
        if action not in ("search", "options", "reserve"):
            return finish("clarify")
        updated = self.decision.apply(chat.needs)
        if action == "reserve" and chat.cards and updated == chat.needs:
            return self.reserve(self.decision.option or 1)
        if self.decision.option is not None:
            return finish("clarify")
        chat.needs = updated
        chat.cards.clear()
        return call("search_events", **updated.model_dump(include=set(Search.model_fields)))

    def reserve(self, number: int):
        if number > len(self.chat.cards):
            return finish("clarify")
        return call("hold_seats", option_id=list(self.chat.cards)[number - 1])

    def find(self, session: str):
        return call(
            "find_seat_options",
            session_id=session,
            **self.chat.needs.model_dump(include=set(Selection.model_fields)),
        )

    def next_step(self, state: State):
        chat = self.chat
        name, result = state["name"], state["result"]
        if name == "search_events":
            chat.sessions = self.tools.sessions.copy()
            if not result:
                return finish("no_sessions")
            seat_request = any(
                getattr(self.decision, key) is not None
                for key in ("quantity", "adjacent", "budget_yuan", "section")
            )
            if self.decision.action == "search" and not seat_request:
                return finish("sessions")
            self.remaining = iter(result[:4])
            return self.find(next(self.remaining)["id"])
        if name == "find_seat_options":
            chat.cards = self.tools.cards.copy()
            if not result:
                if self.replans:
                    return finish("conflict")
                following = next(self.remaining, None)
                if following:
                    return self.find(following["id"])
                return finish("no_seats")
            if self.decision.action == "reserve":
                return self.reserve(1)
            return finish("options")
        if name == "hold_seats":
            if result.get("error") == "SEAT_UNAVAILABLE":
                card = chat.cards[state["args"]["option_id"]]
                # Java reports a group conflict without naming the contested seat.
                self.tools.excluded.update(card["seatIds"])
                chat.cards.clear()
                if self.replans >= 2 or state["count"] + 2 > MAX_DECISIONS:
                    return finish("conflict")
                self.replans += 1
                return self.find(card["sessionId"])
            if result["status"] != "ACTIVE":
                return finish("inactive")
            return finish("held")
        if name == "get_hold":
            card = next(iter(chat.cards.values()))
            check_snapshot(result, card)
            if result["status"] != "ACTIVE":
                chat.cards.clear()
            else:
                card["hold"] = result
            if self.decision.action in ("orders", "tickets"):
                return call(f"list_my_{self.decision.action}")
            return finish("hold" if chat.active else "inactive")
        if name == "release_hold":
            chat.cards.clear()
            return finish("released")
        if name in ("list_my_orders", "list_my_tickets"):
            return finish(self.decision.action)
        return finish("clarify")

    async def execute(self, state: State):
        name, args = state["name"], state["args"]
        self.steps.append(name)
        if self.progress:
            self.progress(name)
        start = monotonic()
        result = {"error": "INTERRUPTED"}
        if name == "hold_seats":
            self.chat.pending = args["option_id"]
            self.chat.original = self.fingerprint
        try:
            result = await self.tools.call(name, args)
            if name == "hold_seats":
                option = args["option_id"]
                card = self.chat.cards[option]
                check_snapshot(result, card)
                self.chat.cards = (
                    {option: dict(card, hold=result)} if result["status"] == "ACTIVE" else {}
                )
                self.chat.pending = None
                self.chat.original = None
        except BackendError as exc:
            result = {"error": exc.code, "status": exc.status}
            if name == "hold_seats" and 400 <= exc.status < 500:
                self.chat.pending = None
                self.chat.original = None
                if exc.status == 409 and exc.code == "SEAT_UNAVAILABLE":
                    return {"result": result}
            raise
        finally:
            self.trace.record(self.id, name, args, result, round(1000 * (monotonic() - start)))
        return {"result": result}

    async def run(self, message: str) -> State:
        self.fingerprint = sha256(message.encode()).digest()
        self.retry = message.strip().casefold() in {"重试预留", "retry hold"}

        async def route(state: State):
            count = state["count"]
            if count >= MAX_DECISIONS:
                if state["name"] == "hold_seats":
                    return self.next_step(state)
                return finish("limit")
            if count == 0:
                self.decision = await self.interpret(message)
                step = self.first()
            else:
                step = self.next_step(state)
            return {**step, "count": count + 1}

        graph = StateGraph(State)
        graph.add_node("decide", route)
        graph.add_node("tool", self.execute)
        graph.add_edge(START, "decide")
        graph.add_conditional_edges("decide", lambda state: "tool" if state["name"] else END)
        graph.add_edge("tool", "decide")
        return await graph.compile().ainvoke({"count": 0})
