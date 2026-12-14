"""Rank seat groups from one published session's inventory."""

from heapq import nsmallest
from itertools import combinations
from operator import itemgetter


def _section(name: str) -> str:
    return name.strip().removesuffix("区").strip().casefold()


def _groups(seats: list[dict], quantity: int, adjacent: bool):
    if not adjacent:
        # Any later seat has at least three cheaper or tied replacements outside
        # its group. The cheapest quantity + 2 seats suffice for the top three.
        cheapest = nsmallest(quantity + 2, seats, key=lambda s: int(s["amountMinor"]))
        yield from combinations(cheapest, quantity)
        return

    block = itemgetter("sectionId", "rowLabel", "blockKey")
    ordered = sorted(seats, key=lambda s: (*block(s), s["positionInRow"]))
    for i in range(len(ordered) - quantity + 1):
        group = ordered[i : i + quantity]
        first = group[0]
        if all(
            block(seat) == block(first) and seat["positionInRow"] == first["positionInRow"] + offset
            for offset, seat in enumerate(group)
        ):
            yield group


def options(
    seats: list[dict],
    quantity: int,
    budget_minor: int | None,
    adjacent: bool,
    section: str | None,
    excluded: set[str],
) -> list[dict]:
    """Return at most three affordable groups using session inventory IDs."""
    if not 1 <= quantity <= 4:
        raise ValueError("Select 1–4 seats")
    available = [
        seat
        for seat in seats
        if seat["status"] == "AVAILABLE"
        and seat["id"] not in excluded
        and seat["currency"] == "CNY"
        and (section is None or _section(seat["sectionName"]) == _section(section))
    ]
    candidates = (
        (sum(int(s["amountMinor"]) for s in group), group)
        for group in _groups(available, quantity, adjacent)
    )
    return [
        {
            "seatIds": [s["id"] for s in group],
            "labels": [f"{s['sectionName']} {s['rowLabel']}-{s['seatNumber']}" for s in group],
            "totalAmountMinor": str(total),
            "currency": "CNY",
        }
        for total, group in nsmallest(3, candidates, key=itemgetter(0))
        if budget_minor is None or total <= budget_minor
    ]
