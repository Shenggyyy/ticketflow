"""Short-lived, authenticated conversations. Only Java knows the current actor."""

import asyncio
from datetime import datetime
from time import monotonic
from uuid import UUID
from zoneinfo import ZoneInfo

import httpx
from langsmith import tracing_context

from .client import BackendError, Client
from .config import TURN_SECONDS, backend_url
from .flow import Conversation, Turn
from .model import decide
from .tools import Reserve, Tools
from .trace import PRIVATE_TEXT, Trace

MESSAGES = {
    "help": (
        (
            "我可以查在售演出，按日期、总预算和连座要求为你推荐 1–4 张票，也能预留或释放座位、查看预留状态、订单和电子票。"
            "想先看看？试试“随便来一张”。只有你点击“确认购买”，才会下单并模拟支付。"
        ),
        (
            "I can find shows, suggest 1–4 seats by date, budget and adjacency, hold or release seats, "
            "and check your hold, orders and tickets. Try “Suggest one ticket”. Only clicking Confirm "
            "purchase places an order and simulates payment."
        ),
    ),
    "private": (
        "请移除账号、密钥等敏感信息，再告诉我你的购票需求。",
        "Please remove private details such as credentials before sending your request.",
    ),
    "conflict": (
        "座位刚被抢走，未能预留其他符合条件的座位。请重新查询。",
        "Those seats were taken. No replacement was held. Search again.",
    ),
    "released": ("已取消预留，座位已释放。", "Hold cancelled and seats released."),
    "stale": ("该方案已失效，请重新查询座位。", "This option is no longer valid. Search again."),
    "no_hold": ("本次对话没有可用的预留。", "This conversation has no active hold."),
    "options": (
        "以下方案符合条件。可以选一个预留，或继续修改条件。",
        "Choose an option to hold or change your filters.",
    ),
    "held": (
        "已预留。请核对座位和总价，点击确认购买才会下单并模拟支付。",
        "Seats held. Check the details and click Confirm purchase to order and simulate payment.",
    ),
    "hold": (
        "这组座位仍在预留中。请先确认购买或放弃。",
        "This hold is active. Confirm or release it first.",
    ),
    "inactive": ("预留已结束，请重新选座。", "The hold has ended. Please select seats again."),
    "no_sessions": (
        "本次搜索没有找到在售场次，请换个日期或关键词。",
        "No on-sale sessions found in this search. Try another date or title.",
    ),
    "no_seats": (
        "检查的场次里没有符合条件的座位。可以调整预算、分区或连座要求。",
        "No matching seats in the sessions checked. Try changing the budget, section or adjacency.",
    ),
    "clarify": (
        "请说明活动、日期、张数或要预留的方案。购买需点击确认。",
        "Specify a show, date, quantity or option to hold. Purchases require a click.",
    ),
    "invalid": (
        "请检查条件，每次可选 1–4 张，预算请用元表示。",
        "Check the filters. Choose 1–4 seats and a budget in yuan.",
    ),
    "unknown": (
        "上次预留结果未知，请发送“重试预留”使用原请求重试。",
        "The hold result is unknown. Send 'retry hold' to repeat the same request.",
    ),
    "limit": ("本轮已到操作上限，请检查当前预留。", "Turn limit reached. Check your hold."),
}


def show_time(row):
    zone = ZoneInfo(row["timezone"])
    return datetime.fromisoformat(row["startTime"]).astimezone(zone).strftime("%Y-%m-%d %H:%M")


def account_reply(code: str, rows: list, en: bool) -> str:
    title = "Recent orders" if code == "orders" else "Recent tickets"
    if not en:
        title = "最近的订单" if code == "orders" else "最近的电子票"
    if not rows:
        return "No results." if en else "暂无记录。"
    lines = [title]
    for row in rows:
        if code == "orders":
            total = int(row["totalAmountMinor"])
            detail = f"{row['currency']} {total // 100}.{total % 100:02d}"
        else:
            seat = f"{row['sectionName']} {row['rowLabel']}-{row['seatNumber']}"
            detail = f"{row['eventName']} · {show_time(row)} · {seat}"
        lines.append(f"#{row['id']} · {row['status']} · {detail}")
    return "\n".join(lines)


def response(turn: Turn, state: dict, language: str) -> dict:
    code = state["code"]
    en = language == "en"
    if code == "reply":
        reply = turn.answer
    elif code == "options" and turn.single:
        card = next(iter(turn.chat.cards.values()))
        total = int(card["totalAmountMinor"])
        price = f"{card['currency']} {total // 100}.{total % 100:02d}"
        details = f"{card['eventName']} · {show_time(card)} · {card['labels'][0]} · {price}"
        reply = (
            f"I suggest {details}. Nothing is held. Choose the option to hold it."
            if en
            else f"推荐这场：{details}。还没有预留，喜欢的话可以点下方按钮预留。"
        )
    elif code == "sessions":
        reply = "\n".join(f"{s['eventName']} · {show_time(s)}" for s in state["result"][:10])
    elif code in ("orders", "tickets"):
        reply = account_reply(code, state["result"], en)
    else:
        reply = MESSAGES[code][en]
    if turn.answer and code in {"options", "sessions", "no_seats", "no_sessions"}:
        if code == "sessions" or (code == "options" and turn.single):
            reply = turn.answer + "\n" + reply
        else:
            reply = turn.answer
    if code == "held" and turn.replans:
        reply = (
            "The original seats were taken. Review the replacement. "
            if en
            else "原座位被抢，已改选，请核对新座位。"
        ) + reply
    if code == "hold":
        reply += " " + turn.chat.active["expiresAt"]
    if turn.tools.truncated:
        reply += " Search limited. Narrow the title." if en else " 搜索范围有限，请缩小关键词范围。"
    return {
        "code": code,
        "reply": reply,
        "steps": turn.steps,
        "turnId": turn.id,
        "cards": [] if turn.chat.pending else list(turn.chat.cards.values()),
        "usage": turn.usage,
    }


class Service:
    def __init__(self, *, trace=None, planner=decide, transport=None):
        self.trace = trace or Trace()
        self.planner = planner
        self.transport = transport
        self.chats = {}

    def session(self, owner, conversation):
        now = monotonic()
        stale = [k for k, c in self.chats.items() if not c.lock.locked() and now - c.used > 1800]
        for key in stale:
            del self.chats[key]
        key = (owner, conversation)
        if key not in self.chats:
            if len(self.chats) >= 512:
                raise BackendError(429, "BUSY")
            self.chats[key] = Conversation()
        return self.chats[key]

    async def chat(
        self, token: str, conversation: str, message: str | Reserve, language="zh", *, progress=None
    ) -> dict:
        conversation = str(UUID(conversation))
        if (isinstance(message, str) and not 1 <= len(message.strip()) <= 500) or language not in (
            "zh",
            "en",
        ):
            raise ValueError("Invalid request")
        async with (
            asyncio.timeout(TURN_SECONDS),
            httpx.AsyncClient(
                base_url=backend_url(), transport=self.transport, timeout=6, trust_env=False
            ) as http,
        ):
            api = Client(http, token)
            user = await api.request("GET", "/me")
            if user["role"] != "USER":
                raise BackendError(403, "USER_REQUIRED")
            chat = self.session(user["id"], conversation)
            async with chat.lock:
                chat.used = monotonic()
                turn = Turn(chat, Tools(api, conversation), self.trace, self.planner, progress)
                try:
                    with tracing_context(enabled=False):
                        if isinstance(message, str) and PRIVATE_TEXT.search(message):
                            state = {"code": "private"}
                        else:
                            state = await turn.run(message, language)
                except ValueError:
                    state = {"code": "invalid"}
                except BackendError:
                    if not chat.pending:
                        raise
                    state = {"code": "unknown"}
                payload = response(turn, state, language)
                if (
                    isinstance(message, str)
                    and state["code"]
                    in {
                        "help",
                        "reply",
                        "options",
                        "sessions",
                        "no_seats",
                        "no_sessions",
                    }
                    and not PRIVATE_TEXT.search(payload["reply"])
                ):
                    chat.history.append(
                        {"user": message[:160], "assistant": payload["reply"][:200]}
                    )
                return payload
