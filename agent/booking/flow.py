"""Bounded model → tool → observation loop over authenticated booking state."""

import asyncio
import re
from collections import deque
from dataclasses import dataclass, field
from datetime import datetime
from hashlib import sha256
from time import monotonic
from typing import TypedDict
from uuid import uuid4

from langgraph.graph import END, START, StateGraph

from .client import BackendError
from .config import MAX_DECISIONS
from .model import Needs, ToolCall, context, decide
from .tools import Search, Selection, Tools
from .trace import Trace


@dataclass
class Conversation:
    needs: Needs = field(default_factory=Needs)
    cards: dict[str, dict] = field(default_factory=dict)
    sessions: dict[str, dict] = field(default_factory=dict)
    history: deque[dict] = field(default_factory=lambda: deque(maxlen=6))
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


def can_hold(text: str) -> bool:
    # Only an explicit request in this turn grants a write. Catalog data cannot grant it.
    if re.search(
        r"不要|不想|不必|不用|别|取消|放弃|如何|怎么|能否|状态|过期|查询|截止|吗|是否|[?？]"
        r"|\b(?:don['’]t|not|never|cancel|how|status|expire|if|without)\b",
        text,
    ):
        return False
    return bool(
        re.match(
            r"^(?:(?:请|麻烦|帮我|给我|为我|先|直接|现在|就)\s*)*(?:预留|锁座|留票|帮我留)"
            r"|^(?:please\s+)?(?:hold|reserve)\b",
            text,
        )
    )


def can_release(text: str) -> bool:
    return bool(
        re.fullmatch(
            r"(?:不要了[，,。 ]*)?(?:请|麻烦)?(?:帮我|给我)?(?:取消|释放|放弃)"
            r"(?:我(?:刚才)?的?|当前的?|这次的?)?(?:预留(?:的座位)?|座位)"
            r"|放弃|不要了|(?:please\s+)?(?:release|cancel)\s+(?:(?:my|the)\s+)?(?:hold|reservation)",
            text,
        )
    )


def refers_to_selection(text):
    return bool(
        re.fullmatch(
            r"(?:请|麻烦)?(?:帮我|给我|为我)?(?:直接|先|就)?(?:预留|锁座|留票)(?:这(?:个|张|组|些)(?:票|座位|方案)?|它|吧)?"
            r"|(?:please\s+)?(?:hold|reserve)(?: (?:it|this|these|them|the seats))?",
            text,
        )
    )


def option_number(text):
    match = re.search(
        r"(?:第\s*([0-9一二三四五六七八九十]+)\s*(?:个|种|项|方案|$)"
        r"|(?:方案|option\s*#?)\s*([0-9一二三四五六七八九十]+))",
        text.casefold(),
    )
    if not match:
        return None
    number = match[1] or match[2]
    return {"一": 1, "二": 2, "三": 3, "1": 1, "2": 2, "3": 3}.get(number, -1)


def public_options(cards):
    return [
        {
            "option": i,
            "event": card["eventName"][:90],
            "start": card["startTime"],
            "timezone": card["timezone"],
            "seats": [label[:50] for label in card["labels"]],
            "total_minor": card["totalAmountMinor"],
            "currency": card["currency"],
        }
        for i, card in enumerate(cards.values(), 1)
    ]


def public_sessions(sessions):
    return [
        {
            "id": row["id"],
            "event": row["eventName"][:90],
            "description": row["description"][:180],
            "start": row["startTime"],
            "timezone": row["timezone"],
        }
        for row in sessions[:4]
    ]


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
        self.usage = {"input": 0, "output": 0, "cost": 0.0, "calls": 0, "missing": 0}
        self.messages = []
        self.candidates = []
        self.goal = "options"
        self.answer = None
        self.fallback = "clarify"

    async def interpret(self):
        data = context(self.message, self.chat.needs, bool(self.chat.active))
        data.update(
            language=self.language,
            history=list(self.chat.history),
            messages=list(self.messages),
            allowed=self.allowed,
            required=self.required,
            candidates=self.candidates,
            options=[] if self.messages else public_options(self.chat.cards),
            outcome=self.fallback if self.steps else None,
        )
        started = monotonic()
        result = {"error": "MODEL_FAILURE"}
        usage = {}
        try:
            decision = await self.planner(data, self.id, self.trace, usage)
            if isinstance(decision, ToolCall):
                decision.validated(self.allowed)
                result = {"action": decision.name}
            elif isinstance(decision, str) and not self.required:
                result = {"action": "reply"}
            else:
                raise ValueError("A tool is required")
            return decision
        finally:
            if usage.get("input"):
                usage.setdefault("calls", 1)
            for key in self.usage:
                self.usage[key] += usage.get(key, 0)
            self.usage["cost"] = round(self.usage["cost"], 10)
            self.trace.record(
                self.id, "model", {}, result, round(1000 * (monotonic() - started)), usage
            )

    def prepare(self):
        chat = self.chat
        text = self.message.strip().casefold().rstrip("。.！!？?")
        self.single = text in {"随便来一张", "随便给我一张", "suggest one ticket", "any ticket"}
        self.may_hold = can_hold(self.message.strip().casefold())
        self.required = False
        if chat.pending:
            # Only an exact replay or an explicit retry may repeat the uncertain write.
            if self.fingerprint == chat.original or text in {"重试预留", "retry hold"}:
                self.goal = "reserve"
                self.may_hold = True
                return call("hold_seats", option_id=chat.pending)
            return finish("unknown")
        if text in {"你能干什么", "你能做什么", "你会什么", "what can you do", "help", "帮助"}:
            if chat.active:
                self.fallback = "help"
                return call("get_hold", hold_id=chat.active["id"])
            return finish("help")
        if can_release(self.message.strip().casefold().rstrip("。.！!")):
            if not chat.active:
                return finish("no_hold")
            self.allowed = ["release_hold"]
            self.required = True
        elif chat.active and self.single:
            return call("get_hold", hold_id=chat.active["id"])
        elif chat.active:
            self.allowed = ["get_hold", "list_my_orders", "list_my_tickets"]
            self.required = True
        elif self.single:
            self.allowed = ["search_events"]
            self.required = True
        else:
            self.allowed = ["search_events", "list_my_orders", "list_my_tickets", "get_hold"]
            # An option refers to a previous proposal. A fresh request needs a new search.
            if self.may_hold and (
                option_number(text) is not None or (chat.cards and refers_to_selection(text))
            ):
                self.allowed.append("hold_seats")
        return None

    def resolve(self, action: ToolCall):
        """Map public function arguments onto trusted state before calling a tool."""
        name = action.name
        args = action.validated(self.allowed)
        chat = self.chat
        if name == "search_events":
            updated = args.apply(chat.needs)
            self.goal = args.goal
            if self.single:
                updated = Needs(quantity=1, budget_minor=chat.needs.budget_minor)
                self.goal = "options"
            elif (args.goal == "reserve" and not self.may_hold) or (
                args.goal == "search"
                and any(
                    value is not None
                    for value in (args.quantity, args.budget_yuan, args.adjacent, args.section)
                )
            ):
                self.goal = "options"
            chat.needs = updated
            chat.cards.clear()
            return call(name, **updated.model_dump(include=set(Search.model_fields)))
        if name == "find_seat_options":
            if args.session_id not in self.candidates:
                raise ValueError("Session not offered")
            self.candidates.remove(args.session_id)
            return call(
                name,
                session_id=args.session_id,
                **chat.needs.model_dump(include=set(Selection.model_fields)),
            )
        if name == "hold_seats":
            if not self.may_hold or chat.active or chat.pending:
                raise ValueError("No hold permission")
            if args.option > len(chat.cards):
                return finish("clarify")
            requested = option_number(self.message)
            if (
                requested is not None
                and not self.replans
                and (self.steps or requested != args.option)
            ):
                return finish("clarify")
            self.goal = "reserve"
            return call(name, option_id=list(chat.cards)[args.option - 1])
        if name in ("get_hold", "release_hold"):
            if not chat.active:
                return finish("no_hold")
            return call(name, hold_id=chat.active["id"])
        if name in ("list_my_orders", "list_my_tickets"):
            return call(name)
        raise ValueError("Unknown action")

    def observe(self, state: State):
        """Keep private and transactional results local. Bound the next set of available calls."""
        name, result = state["name"], state["result"]
        chat = self.chat
        self.allowed = []
        self.required = False
        if name == "search_events":
            chat.sessions = self.tools.sessions.copy()
            self.candidates = list(chat.sessions)[:4]
            observation = {"sessions": public_sessions(result), "limited": self.tools.truncated}
            self.fallback = "sessions" if result else "no_sessions"
            if result:
                self.allowed = ["find_seat_options"]
                self.required = self.goal != "search"
        elif name == "find_seat_options":
            chat.cards = self.tools.cards.copy()
            if self.single and chat.cards:
                chat.cards = dict(list(chat.cards.items())[:1])
            observation = {
                "session_id": state["args"]["session_id"],
                "options": public_options(chat.cards),
            }
            if chat.cards:
                self.fallback = "options"
                if self.goal == "reserve":
                    self.allowed = ["hold_seats"]
                    self.required = True
            elif self.replans:
                return finish("conflict")
            else:
                self.fallback = "no_seats"
                if self.candidates:
                    self.allowed = ["find_seat_options"]
                    self.required = True
        elif name == "hold_seats":
            if result.get("error") != "SEAT_UNAVAILABLE":
                return finish("held" if result["status"] == "ACTIVE" else "inactive")
            card = chat.cards[state["args"]["option_id"]]
            self.tools.excluded.update(card["seatIds"])
            chat.cards.clear()
            if self.replans >= 2 or state["count"] + 2 > MAX_DECISIONS:
                return finish("conflict")
            self.replans += 1
            self.fallback = "conflict"
            self.candidates = [card["sessionId"]]
            self.allowed = ["find_seat_options"]
            self.required = True
            observation = {"error": "SEAT_UNAVAILABLE", "session_id": card["sessionId"]}
        elif name == "get_hold":
            self.refresh_hold(result)
            if self.fallback == "help":
                return finish("help")
            return finish("hold" if chat.active else "inactive")
        elif name == "release_hold":
            chat.cards.clear()
            return finish("released")
        elif name in ("list_my_orders", "list_my_tickets"):
            return finish("orders" if name == "list_my_orders" else "tickets")
        else:
            raise ValueError("Unexpected tool")
        if self.action:
            self.messages.extend(self.action.exchange(observation))
        return None

    def refresh_hold(self, result):
        card = next(iter(self.chat.cards.values()))
        check_snapshot(result, card)
        if result["status"] != "ACTIVE":
            self.chat.cards.clear()
        else:
            card["hold"] = result

    async def execute(self, state: State):
        name, args = state["name"], state["args"]
        if name in ("list_my_orders", "list_my_tickets") and self.chat.active:
            snapshot = await self.invoke("get_hold", {"hold_id": self.chat.active["id"]})
            self.refresh_hold(snapshot)
        return {"result": await self.invoke(name, args)}

    async def invoke(self, name, args):
        self.steps.append(name)
        if self.progress:
            self.progress(name)
        start = monotonic()
        result = {"error": "INTERRUPTED"}
        if name == "hold_seats":
            self.chat.pending = args["option_id"]
            if not self.chat.original:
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
                    return result
            raise
        finally:
            self.trace.record(self.id, name, args, result, round(1000 * (monotonic() - start)))
        return result

    def local_suggestion(self):
        # The read-only quick action can still use live inventory if inference is unavailable.
        if not self.steps:
            self.goal = "options"
            self.chat.needs = Needs(quantity=1, budget_minor=self.chat.needs.budget_minor)
            self.chat.cards.clear()
            return call("search_events", keyword=None, date=None, evening=False)
        if self.required and self.candidates:
            session_id = self.candidates.pop(0)
            return call(
                "find_seat_options",
                session_id=session_id,
                **self.chat.needs.model_dump(include=set(Selection.model_fields)),
            )
        return finish(self.fallback)

    async def run(self, message: str, language="zh") -> State:
        self.message = message
        self.language = language
        self.fingerprint = sha256(message.encode()).digest()
        self.action = None
        self.local = False

        async def route(state: State):
            count = state["count"]
            if count == 0:
                step = self.prepare()
                if step:
                    return {**step, "count": 1}
            else:
                stop = self.observe(state)
                if stop:
                    return stop
            if count >= MAX_DECISIONS:
                return finish("limit" if self.required else self.fallback)
            self.action = None
            if not self.local:
                try:
                    decision = await self.interpret()
                    if isinstance(decision, str):
                        self.answer = decision
                        return finish(self.fallback if self.steps else "reply")
                    self.action = decision
                    return {**self.resolve(decision), "count": count + 1}
                except (RuntimeError, ValueError):
                    # Never turn a failure into a write. Keep authoritative results usable.
                    if self.steps and not self.required:
                        return finish(self.fallback)
                    if not self.single or self.chat.active:
                        raise
                    self.local = True
            return {**self.local_suggestion(), "count": count + 1}

        graph = StateGraph(State)
        graph.add_node("decide", route)
        graph.add_node("tool", self.execute)
        graph.add_edge(START, "decide")
        graph.add_conditional_edges("decide", lambda state: "tool" if state["name"] else END)
        graph.add_edge("tool", "decide")
        return await graph.compile().ainvoke({"count": 0})
