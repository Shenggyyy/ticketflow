from itertools import combinations

import pytest

from booking.seats import options


def seat(position, **overrides):
    return {
        "id": str(100 + position),
        "seatId": str(position),
        "sectionId": "10",
        "sectionName": "A区",
        "rowLabel": "L",
        "seatNumber": str(position),
        "positionInRow": position,
        "blockKey": "left",
        "amountMinor": "12000",
        "currency": "CNY",
        "status": "AVAILABLE",
        **overrides,
    }


def test_adjacency_uses_physical_order_and_returns_inventory_ids():
    seats = [seat(2, id="999", seatNumber="6"), seat(1, seatNumber="4")]
    assert options(seats, 2, 24000, True, " a ", set()) == [
        {
            "seatIds": ["101", "999"],
            "labels": ["A区 L-4", "A区 L-6"],
            "totalAmountMinor": "24000",
            "currency": "CNY",
        }
    ]


@pytest.mark.parametrize(
    "change",
    [{"sectionId": "20"}, {"rowLabel": "M"}, {"blockKey": "right"}, {"positionInRow": 3}],
)
def test_adjacency_stops_at_boundaries_and_gaps(change):
    seats = [seat(1), seat(2, **change)]
    assert options(seats, 2, None, True, None, set()) == []
    assert options(seats, 2, None, False, None, set())[0]["seatIds"] == ["101", "102"]


@pytest.mark.parametrize("adjacent", [True, False])
def test_total_budget_inclusive_to_the_cent(adjacent):
    seats = [seat(1), seat(2, amountMinor="12001")]
    assert options(seats, 2, 24000, adjacent, None, set()) == []
    assert options(seats, 2, 24001, adjacent, None, set())[0]["totalAmountMinor"] == "24001"


def test_integer_precision_and_zero_budget():
    cents = 9_007_199_254_740_993
    seats = [seat(1, amountMinor="0"), seat(2, amountMinor=str(cents))]
    assert options(seats, 1, 0, False, None, set())[0]["seatIds"] == ["101"]
    assert options(seats, 2, cents - 1, True, None, set()) == []
    assert options(seats, 2, cents, True, None, set())[0]["totalAmountMinor"] == str(cents)


@pytest.mark.parametrize("adjacent", [True, False])
def test_skip_conflicts_unavailable_and_other_sections(adjacent):
    seats = [
        seat(1, status="HELD"),
        seat(2, status="SOLD"),
        seat(3, sectionId="11", sectionName="AA区"),
        seat(4),
        seat(5),
        seat(6),
    ]
    result = options(seats, 2, None, adjacent, "A区", {"104"})
    assert [group["seatIds"] for group in result] == [["105", "106"]]


@pytest.mark.parametrize("quantity", [1, 2, 3, 4])
def test_cheapest_three_match_exhaustive_search(quantity):
    prices = [18000, 30000, 12000, 14000, 6000, 14000, 10000, 5000]
    seats = [seat(i, amountMinor=str(price)) for i, price in enumerate(prices, 1)]
    expected = sorted(map(sum, combinations(prices, quantity)))[:3]
    result = options(seats, quantity, None, False, None, set())
    assert [int(group["totalAmountMinor"]) for group in result] == expected
    assert len({tuple(group["seatIds"]) for group in result}) == 3


@pytest.mark.parametrize("quantity", [0, 5])
def test_reject_invalid_quantity(quantity):
    with pytest.raises(ValueError):
        options([seat(1)], quantity, None, False, None, set())
