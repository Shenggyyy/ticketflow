import asyncio
import json
from contextlib import suppress
from typing import Annotated, Literal
from uuid import UUID

from fastapi import Depends, FastAPI, Header, HTTPException, Response
from fastapi.responses import StreamingResponse
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import Field

from .client import BackendError
from .service import Service
from .tools import Reserve, Strict

app = FastAPI(title="TicketFlow Booking")


async def get_service():
    if not hasattr(app.state, "service"):
        app.state.service = Service()
    return app.state.service


class ConversationRequest(Strict):
    conversationId: str
    language: Literal["zh", "en"] = "zh"


class Chat(ConversationRequest):
    message: str = Field(min_length=1, max_length=500)


class HoldCard(ConversationRequest):
    action: Literal["hold"]
    optionId: str = Field(pattern=r"^[0-9a-f]{32}$")


async def stream_chat(service: Service, *args):
    events = asyncio.Queue()

    async def run():
        try:
            return await service.chat(*args, progress=events.put_nowait)
        finally:
            events.put_nowait(None)

    task = asyncio.create_task(run())
    # Preserve normal HTTP authentication errors before any tool has started.
    try:
        first = await events.get()
    except asyncio.CancelledError:
        task.cancel()
        raise
    if first is None:
        return await task

    async def lines():
        try:
            step = first
            while step is not None:
                yield json.dumps({"step": step}) + "\n"
                step = await events.get()
            yield json.dumps({"result": await task}, ensure_ascii=False) + "\n"
        except (BackendError, TimeoutError, RuntimeError, ValueError):
            yield '{"error":true}\n'
        finally:
            task.cancel()
            with suppress(asyncio.CancelledError, Exception):
                await task

    return StreamingResponse(
        lines(),
        media_type="application/x-ndjson",
        headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
    )


@app.post("/agent/chat")
async def chat(
    body: Chat | HoldCard,
    response: Response,
    auth: Annotated[HTTPAuthorizationCredentials, Depends(HTTPBearer())],
    service: Annotated[Service, Depends(get_service)],
    accept: Annotated[str, Header()] = "",
):
    response.headers["Cache-Control"] = "no-store"
    try:
        request = body.message if isinstance(body, Chat) else Reserve(option_id=body.optionId)
        args = (auth.credentials, str(UUID(body.conversationId)), request, body.language)
        if "application/x-ndjson" in accept:
            return await stream_chat(service, *args)
        return await service.chat(*args)
    except ValueError:
        raise HTTPException(422, "Invalid conversation") from None
    except BackendError as exc:
        raise HTTPException(exc.status if 400 <= exc.status < 500 else 502, exc.code) from None
    except TimeoutError:
        raise HTTPException(504, "Turn timed out") from None
    except RuntimeError:
        raise HTTPException(503, "Booking service unavailable") from None


@app.get("/agent/health")
async def health():
    return {"status": "UP"}
