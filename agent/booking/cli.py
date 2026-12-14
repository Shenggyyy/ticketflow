"""Interactive booking against the local Java demo. The token stays in memory."""

import asyncio
from getpass import getpass
from uuid import uuid4

from .client import BackendError
from .service import Service


async def main():
    token = getpass("TicketFlow USER access token: ")
    service = Service()
    conversation = str(uuid4())
    while message := input("> ").strip():
        try:
            reply = await service.chat(token, conversation, message)
        except (RuntimeError, BackendError, TimeoutError):
            print("Request unavailable. Verify the local services and credentials.")
            continue
        print(reply["reply"], " / ".join(reply["steps"]))
        for i, card in enumerate(reply["cards"], 1):
            amount = int(card["totalAmountMinor"])
            print(
                i,
                card["eventName"],
                card["startTime"],
                ", ".join(card["labels"]),
                f"CNY {amount // 100}.{amount % 100:02d}",
            )
            if card["hold"]:
                print("Expires", card["hold"]["expiresAt"])


if __name__ == "__main__":
    asyncio.run(main())
