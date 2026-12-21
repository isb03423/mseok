import io
from collections.abc import AsyncIterator, Iterator
from contextlib import asynccontextmanager
from math import ceil
from threading import Condition

from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import HTMLResponse, StreamingResponse

from ultrasonic_sensor import ultrasonic_readings

WIDTH, HEIGHT = 640, 480
TARGET_FPS = 62.5
BITRATE = 12_000_000
FRAME_TIMEOUT_SECONDS = 2


class LatestFrame(io.BufferedIOBase):
    def __init__(self) -> None:
        super().__init__()
        self.condition = Condition()
        self.part = b""
        self.sequence = 0
        self.stopped = False

    def writable(self) -> bool:
        return True

    def write(self, jpeg: bytes) -> int:
        # 카메라가 인코딩한 JPEG를 한 번만 포장해 모든 연결에서 공유합니다.
        header = (f"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(jpeg)}\r\n\r\n").encode("ascii")
        part = b"".join((header, jpeg, b"\r\n"))
        with self.condition:
            self.part = part
            self.sequence += 1
            self.condition.notify_all()
        return len(jpeg)

    def frames(self) -> Iterator[bytes]:
        last_sequence = 0
        while True:
            with self.condition:
                has_frame = self.condition.wait_for(
                    lambda previous=last_sequence: self.stopped or self.sequence != previous,
                    timeout=FRAME_TIMEOUT_SECONDS,
                )
                if not has_frame or self.stopped:
                    return
                # 연결이 느린 경우도 이전 프레임을 쌓지 않고 가장 최근 프레임만 가져갑니다.
                last_sequence = self.sequence
                part = self.part
            yield part

    def stop(self) -> None:
        with self.condition:
            self.stopped = True
            self.condition.notify_all()


@asynccontextmanager
async def lifespan(app: FastAPI) -> AsyncIterator[None]:
    from libcamera import ColorSpace
    from picamera2 import Picamera2
    from picamera2.encoders import MJPEGEncoder
    from picamera2.outputs import FileOutput

    camera = Picamera2()
    output = LatestFrame()
    try:
        modes = camera.sensor_modes
        # 센서 모드의 실제 프레임률 표시에 소수점 오차가 있을 수 있습니다.
        candidates = [
            mode
            for mode in modes
            if mode["fps"] >= TARGET_FPS * 0.998 and mode["size"][0] >= WIDTH and mode["size"][1] >= HEIGHT
        ]
        if not candidates:
            available = ", ".join(f"{mode['size']}: {mode['fps']:.2f}fps" for mode in modes)
            raise RuntimeError(f"{TARGET_FPS}fps를 지원하는 센서 모드가 없습니다. 사용 가능 모드 [{available}]")

        mode = min(candidates, key=lambda item: item["size"][0] * item["size"][1])
        period_us = ceil(1_000_000 / min(TARGET_FPS, mode["fps"]))
        camera.configure(
            camera.create_video_configuration(
                main={"size": (WIDTH, HEIGHT), "format": "YUV420"},
                sensor={"output_size": mode["size"], "bit_depth": mode["bit_depth"]},
                # JPEG용 풀레인지 색 공간과 카메라의 자동 화이트밸런스를 사용합니다.
                colour_space=ColorSpace.Sycc(),
                controls={"FrameDurationLimits": (period_us, period_us), "AwbEnable": True},
                buffer_count=6,
            )
        )
        camera.start_recording(MJPEGEncoder(bitrate=BITRATE), FileOutput(output))
        app.state.frames = output
        try:
            with ultrasonic_readings() as readings:
                app.state.ultrasonic = readings
                yield
        finally:
            output.stop()
            camera.stop_recording()
    finally:
        output.close()
        camera.close()


app = FastAPI(lifespan=lifespan)


@app.get("/", response_class=HTMLResponse)
def home() -> str:
    return f"""<!doctype html>
<html lang="ko">
<head><meta charset="utf-8"><title>Raspberry Pi Camera</title></head>
<body>
  <h2>Raspberry Pi 4 Camera</h2>
  <img src="/video" width="{WIDTH}" height="{HEIGHT}" alt="라즈베리파이 실시간 카메라">
  <p><a href="/distance">초음파 거리 조회</a></p>
</body>
</html>"""


@app.get("/video")
def video(request: Request) -> StreamingResponse:
    return StreamingResponse(
        request.app.state.frames.frames(),
        media_type="multipart/x-mixed-replace; boundary=frame",
        headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
    )


@app.get("/distance")
def distance(request: Request) -> dict[str, float | str]:
    sample = request.app.state.ultrasonic.latest()
    if sample is None:
        raise HTTPException(status_code=503, detail="초음파 거리 측정값을 사용할 수 없습니다.")
    return sample
