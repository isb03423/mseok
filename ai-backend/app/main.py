from fastapi import FastAPI

app = FastAPI(title="명석한지성 AI 백엔드")


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}
