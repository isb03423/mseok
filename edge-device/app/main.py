from collections.abc import AsyncIterator
from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.responses import HTMLResponse

from app.camera import HEIGHT, WIDTH, camera_frames
from app.camera import router as camera_router
from app.ultrasonic import router as ultrasonic_router
from app.ultrasonic import ultrasonic_readings


@asynccontextmanager
async def lifespan(application: FastAPI) -> AsyncIterator[None]:
    with camera_frames() as frames, ultrasonic_readings(frames.request_final_frame) as readings:
        application.state.frames = frames
        application.state.ultrasonic = readings
        try:
            yield
        finally:
            application.state.frames = None
            application.state.ultrasonic = None


app = FastAPI(title="명석한지성 Edge Device", lifespan=lifespan)
app.include_router(camera_router)
app.include_router(ultrasonic_router)


@app.get("/", response_class=HTMLResponse)
def home() -> str:
    return f"""<!doctype html>
<html lang="ko">
<head><meta charset="utf-8"><title>Raspberry Pi 5 Webcam</title></head>
<body>
  <h2>Raspberry Pi 5 Webcam</h2>
  <img src="/video" width="{WIDTH}" height="{HEIGHT}" alt="라즈베리파이 실시간 카메라">
  <p><a href="/distance">초음파 거리 조회</a></p>
  <p><a href="/distance/stream">초음파 실시간 거리</a></p>
</body>
</html>"""
