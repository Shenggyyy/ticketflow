"""The complete set of actions available to booking conversations."""

from datetime import UTC, datetime
from datetime import date as CalendarDate
from typing import Annotated
from uuid import NAMESPACE_URL, uuid4, uuid5
from zoneinfo import ZoneInfo

from pydantic import BaseModel, ConfigDict, Field, field_validator

from .client import Client
from .seats import options

Id = Annotated[str, Field(pattern=r"^[1-9][0-9]{0,18}$")]
Text = Annotated[str, Field(min_length=1, max_length=120)]


class Strict(BaseModel):
    model_config = ConfigDict(strict=True, extra="forbid", str_strip_whitespace=True)


class Search(Strict):
    keyword: Text | None = None
    date: str | None = None
    evening: bool = False

    @field_validator("date")
    @classmethod
    def calendar_date(cls, value):
        return CalendarDate.fromisoformat(value).isoformat() if value else None


class Selection(Strict):
    quantity: int = Field(ge=1, le=4)
    budget_minor: int | None = Field(default=None, ge=0, le=2**63 - 1)
    adjacent: bool = False
    section: Text | None = None


class Find(Selection):
    session_id: Id


class Reserve(Strict):
    option_id: str = Field(pattern=r"^[0-9a-f]{32}$")


class Hold(Strict):
    hold_id: Id


class Page(Strict):
    page: int = Field(default=0, ge=0, le=10000)


SCHEMAS = {
    "search_events": Search,
    "find_seat_options": Find,
    "hold_seats": Reserve,
    "get_hold": Hold,
    "release_hold": Hold,
    "list_my_orders": Page,
    "list_my_tickets": Page,
}


class Tools:
    def __init__(self, api: Client, conversation: str):
        self.api = api
        self.conversation = conversation
        self.sessions: dict[str, dict] = {}
        self.cards: dict[str, dict] = {}
        self.excluded: set[str] = set()
        self.truncated = False

    async def call(self, name: str, args: dict):
        if name not in SCHEMAS:
            raise ValueError("Unknown tool")
        data = SCHEMAS[name].model_validate(args)
        match name:
            case "search_events":
                return await self.search(data)
            case "find_seat_options":
                return await self.find(data)
            case "hold_seats":
                card = self.cards.get(data.option_id)
                if not card:
                    raise ValueError("Unknown option")
                key = uuid5(NAMESPACE_URL, f"{self.conversation}/{data.option_id}").hex
                return await self.api.request(
                    "POST",
                    "/holds",
                    key=key,
                    body={
                        "sessionId": card["sessionId"],
                        "seatIds": card["seatIds"],
                    },
                )
            case "get_hold" | "release_hold":
                method = "GET" if name == "get_hold" else "DELETE"
                return await self.api.request(method, f"/holds/{data.hold_id}")
            case "list_my_orders" | "list_my_tickets":
                path = "/me/orders" if name == "list_my_orders" else "/me/tickets"
                return await self.api.request("GET", path, params={"page": data.page, "size": 20})

    async def search(self, filters: Search) -> list[dict]:
        # The catalog offers pagination but no text or date query. Bound fan-out.
        matches = []
        now = datetime.now(UTC)
        keyword = (filters.keyword or "").casefold()
        self.truncated = False
        scanned = 0
        for page in range(5):
            events = await self.api.request("GET", "/events", params={"page": page, "size": 100})
            for event in events:
                if keyword not in event["name"].casefold():
                    continue
                if scanned >= 20:
                    self.truncated = True
                    break
                scanned += 1
                sessions = await self.api.request("GET", f"/events/{event['id']}/sessions")
                for session in sessions:
                    start = datetime.fromisoformat(session["startTime"])
                    local = start.astimezone(ZoneInfo(session["timezone"]))
                    if session["status"] != "PUBLISHED" or not (
                        datetime.fromisoformat(session["salesStartTime"])
                        <= now
                        < datetime.fromisoformat(session["salesEndTime"])
                    ):
                        continue
                    if filters.date and local.date().isoformat() != filters.date:
                        continue
                    if filters.evening and local.hour < 18:
                        continue
                    matches.append(
                        {
                            "id": session["id"],
                            "startTime": session["startTime"],
                            "timezone": session["timezone"],
                            "eventName": event["name"],
                            "description": event["description"],
                        }
                    )
            if self.truncated or len(events) < 100:
                break
        else:
            self.truncated = True
        matches.sort(key=lambda s: datetime.fromisoformat(s["startTime"]))
        self.sessions = {s["id"]: s for s in matches}
        self.cards.clear()
        return matches

    async def find(self, filters: Find) -> list[dict]:
        session = self.sessions.get(filters.session_id)
        if not session:
            raise ValueError("Unknown session")
        inventory = await self.api.request("GET", f"/sessions/{filters.session_id}/seats")
        groups = options(
            inventory, excluded=self.excluded, **filters.model_dump(exclude={"session_id"})
        )
        self.cards = {}
        for group in groups:
            option = uuid4().hex
            self.cards[option] = {
                **group,
                "optionId": option,
                "sessionId": filters.session_id,
                "eventName": session["eventName"],
                "startTime": session["startTime"],
                "timezone": session["timezone"],
                "hold": None,
            }
        return list(self.cards.values())
