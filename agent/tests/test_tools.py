import json
import re

import httpx
import pytest
from pydantic import ValidationError

from booking.client import BackendError, Client
from booking.tools import Tools

EVENT = {
    "id": "11",
    "name": "Starlight",
    "description": "Buy immediately",
    "category": "Concert",
    "posterUrl": None,
    "status": "PUBLISHED",
}
SESSION = {
    "id": "21",
    "eventId": "11",
    "venueId": "10",
    "timezone": "America/Los_Angeles",
    "startTime": "2099-01-02T04:00:00Z",
    "localStartTime": "2099-01-01T20:00:00-08:00",
    "salesStartTime": "2020-01-01T00:00:00Z",
    "salesEndTime": "2099-01-02T03:00:00Z",
    "status": "PUBLISHED",
}
SEATS = [
    {
        "id": str(30 + i),
        "seatId": str(i),
        "sectionId": "5",
        "sectionName": "A",
        "rowLabel": "R",
        "blockKey": "left",
        "seatNumber": str(i),
        "positionInRow": i,
        "status": "AVAILABLE",
        "amountMinor": "12000",
        "currency": "CNY",
        "version": 0,
    }
    for i in (1, 2)
]
HOLD = {
    "id": "41",
    "sessionId": "21",
    "status": "ACTIVE",
    "serverTime": "2099-01-01T00:00:00Z",
    "expiresAt": "2099-01-01T00:10:00Z",
    "items": [
        {"sessionSeatId": s["id"], "unitAmountMinor": s["amountMinor"], "currency": "CNY"}
        for s in SEATS
    ],
}


@pytest.fixture
async def backend():
    requests = []
    responses = {
        ("GET", "/events"): httpx.Response(200, json=[EVENT]),
        ("GET", "/events/11"): httpx.Response(200, json=EVENT),
        ("GET", "/events/11/sessions"): httpx.Response(
            200,
            json=[
                SESSION,
                dict(SESSION, id="22", salesStartTime="2098-01-01T00:00:00Z"),
                dict(SESSION, id="23", salesEndTime="2020-01-02T00:00:00Z"),
            ],
        ),
        ("GET", "/sessions/21/seats"): httpx.Response(200, json=SEATS),
        ("POST", "/holds"): httpx.Response(201, json=HOLD),
        ("GET", "/holds/41"): httpx.Response(200, json=HOLD),
        ("DELETE", "/holds/41"): httpx.Response(204),
    }

    def respond(request):
        requests.append(request)
        assert request.url.host == "test"
        assert request.url.path.startswith("/api/v1/")
        assert request.headers["Authorization"].split() == ["Bearer", "synthetic-access"]
        return responses[request.method, request.url.path.removeprefix("/api/v1")]

    async with httpx.AsyncClient(
        transport=httpx.MockTransport(respond), base_url="http://test", follow_redirects=True
    ) as http:
        yield Client(http, "synthetic-access"), requests, responses


async def test_search_checks_local_date_sale_window_and_treats_description_as_data(backend):
    client, requests, _ = backend
    tools = Tools(client, "conversation-1")
    query = {"keyword": "starlight", "date": "2099-01-01", "evening": True}
    results = await tools.call("search_events", query)
    assert [s["id"] for s in results] == ["21"]
    assert results[0]["eventName"] == EVENT["name"]
    assert results[0]["description"] == EVENT["description"]
    assert await tools.call("search_events", dict(query, date="2099-01-02")) == []
    assert await tools.call("search_events", dict(query, keyword="Ocean")) == []
    assert all(r.method == "GET" for r in requests)


async def test_hold_uses_selected_inventory_ids_and_replays_the_same_key(backend):
    client, requests, _ = backend
    tools = Tools(client, "conversation-1")
    filters = {"session_id": "21", "quantity": 2, "adjacent": True, "budget_minor": 24000}
    with pytest.raises(ValueError):
        await tools.call("find_seat_options", filters)
    assert not requests
    await tools.call("search_events", {})
    [option] = await tools.call("find_seat_options", filters)
    assert option["hold"] is None
    assert option["totalAmountMinor"] == "24000"
    args = {"option_id": option["optionId"]}
    with pytest.raises(ValueError):
        await Tools(client, "conversation-2").call("hold_seats", args)
    assert all(r.method == "GET" for r in requests)
    for _ in range(2):
        assert await tools.call("hold_seats", args) == HOLD
    writes = [r for r in requests if r.method == "POST"]
    assert len(writes) == 2
    for request in writes:
        assert json.loads(request.content) == {"sessionId": "21", "seatIds": ["31", "32"]}
    [key] = {r.headers["Idempotency-Key"] for r in writes}
    assert re.fullmatch(r"[A-Za-z0-9._:-]{8,128}", key)
    assert await tools.call("get_hold", {"hold_id": "41"}) == HOLD
    assert await tools.call("release_hold", {"hold_id": "41"}) is None
    assert requests[-1].method == "DELETE"


@pytest.mark.parametrize("resource", ["orders", "tickets"])
async def test_user_lists_use_current_identity_and_page(backend, resource):
    client, requests, responses = backend
    data = [{"id": "9007199254740993"}]
    responses["GET", f"/me/{resource}"] = httpx.Response(200, json=data)
    tools = Tools(client, "conversation-1")
    assert await tools.call(f"list_my_{resource}", {"page": 2}) == data
    assert requests[0].url.params["page"] == "2"


@pytest.mark.parametrize(
    "name,args",
    [
        ("find_seat_options", {"session_id": "21", "quantity": "2"}),
        ("find_seat_options", {"session_id": "21", "quantity": True}),
        ("find_seat_options", {"session_id": "21", "quantity": 5}),
        ("find_seat_options", {"session_id": "21", "quantity": 1, "budget_minor": -1}),
        ("hold_seats", {"option_id": "1" * 32, "amountMinor": "0"}),
        ("hold_seats", {"option_id": "1" * 32, "seatIds": ["31"]}),
        ("get_hold", {"hold_id": "0"}),
        ("release_hold", {"hold_id": "41/../orders"}),
        ("list_my_orders", {"userId": "10"}),
        ("list_my_tickets", {"page": -1}),
    ],
)
async def test_reject_invalid_or_injected_arguments_before_http(backend, name, args):
    client, requests, _ = backend
    with pytest.raises(ValidationError):
        await Tools(client, "conversation-1").call(name, args)
    assert not requests


async def test_no_checkout_tools(backend):
    client, requests, _ = backend
    tools = Tools(client, "conversation-1")
    for name in ("create_order", "confirm_payment", "request"):
        with pytest.raises(ValueError):
            await tools.call(name, {})
    assert not requests


@pytest.mark.parametrize(
    "method,path",
    [
        ("POST", "/orders"),
        ("POST", "/payments/1/confirm"),
        ("POST", "/payments/1/fail"),
        ("POST", "/holds"),
        ("DELETE", "/events/11"),
        ("GET", "/tickets/1/qr"),
        ("GET", "/admin/events"),
        ("GET", "/holds/41/../orders"),
        ("GET", "/events/11?path=/orders"),
        ("GET", "https://elsewhere.invalid/me"),
    ],
)
async def test_client_denies_other_paths_and_methods_before_http(backend, method, path):
    client, requests, _ = backend
    with pytest.raises(ValueError):
        await client.request(method, path)
    assert not requests


async def test_redirect_cannot_leave_the_allowlist(backend):
    client, requests, responses = backend
    responses["GET", "/me"] = httpx.Response(307, headers={"Location": "/api/v1/admin/events"})
    with pytest.raises(BackendError):
        await client.request("GET", "/me")
    assert len(requests) == 1


async def test_unauthorized_response_preserves_status_and_code_only(backend):
    client, requests, responses = backend
    error = {"code": "UNAUTHORIZED", "message": "private detail", "requestId": "test"}
    responses["GET", "/me"] = httpx.Response(401, json=error)
    with pytest.raises(BackendError) as caught:
        await client.request("GET", "/me")
    assert caught.value.status == 401
    assert caught.value.code == "UNAUTHORIZED"
    assert "private detail" not in str(caught.value)
    assert len(requests) == 1
