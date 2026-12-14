import os
from urllib.parse import urlsplit

MODEL = "gpt-5.4-mini-2026-03-17"
INPUT_PER_MILLION = 0.75
CACHED_INPUT_PER_MILLION = 0.075
OUTPUT_PER_MILLION = 4.50
TURN_SECONDS = 60
MAX_DECISIONS = 8


def backend_url() -> str:
    origin = os.getenv("TICKETFLOW_BACKEND_URL", "http://127.0.0.1:8080")
    url = urlsplit(origin)
    if (
        url.scheme not in ("http", "https")
        or url.hostname not in {"localhost", "127.0.0.1", "::1"}
        or url.username is not None
        or url.password is not None
        or url.path not in ("", "/")
        or url.query
        or url.fragment
    ):
        raise ValueError("Expected a loopback TicketFlow origin")
    return origin.rstrip("/")
