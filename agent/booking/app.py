from typing import Annotated, Literal
from uuid import UUID

from fastapi import Depends, FastAPI, HTTPException, Response
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from pydantic import Field

from .client import BackendError
from .service import Service
from .tools import Strict

app = FastAPI(title="TicketFlow Booking")
service = Service()


class Chat(Strict):
    conversationId: str
    message: str = Field(min_length=1, max_length=500)
    language: Literal["zh", "en"] = "zh"


@app.post("/agent/chat")
async def chat(
    body: Chat,
    response: Response,
    auth: Annotated[HTTPAuthorizationCredentials, Depends(HTTPBearer())],
):
    response.headers["Cache-Control"] = "no-store"
    try:
        return await service.chat(
            auth.credentials, str(UUID(body.conversationId)), body.message, body.language
        )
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
