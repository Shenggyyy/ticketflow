from fastapi import FastAPI

app = FastAPI(title="TicketFlow Booking")


@app.get("/agent/health")
async def health():
    return {"status": "UP"}
