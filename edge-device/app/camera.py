import io
import logging
import os
from collections.abc import Iterator
from contextlib import contextmanager
from threading import Condition, Event, Thread
from time import monotonic

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import StreamingResponse
from typing_extensions import Buffer

WIDTH, HEIGHT = 1280, 720
TARGET_FPS = 30
FRAME_TIMEOUT_SECONDS = 2
FINAL_FRAME_TIMEOUT_SECONDS = 1.0
logger = logging.getLogger("uvicorn.error")
router = APIRouter()


class LatestFrame(io.BufferedIOBase):
    def __init__(self) -> None:
        super().__init__()
        self.condition = Condition()
        self.part = b""
        self.sequence = 0
        self.stopped = False
        self._pending_final: tuple[str, float] | None = None
        self._final_frame: tuple[str, bytes] | None = None

    def writable(self) -> bool:
        return True

    def write(self, jpeg: Buffer, /) -> int:
        # JPEG를 한 번만 포장해 모든 연결에서 공유합니다.
        frame = bytes(jpeg)
        header = (f"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: {len(frame)}\r\n\r\n").encode("ascii")
        part = b"".join((header, frame, b"\r\n"))
        with self.condition:
            self.part = part
            self.sequence += 1
            if self._pending_final is not None:
                trigger_id, deadline = self._pending_final
                if monotonic() <= deadline:
                    self._final_frame = (trigger_id, frame)
                self._pending_final = None
            self.condition.notify_all()
        return len(frame)

    def request_final_frame(self, trigger_id: str) -> None:
        # 감지 순간 이후 처음 도착하는 JPEG를 저장하고 이후 프레임으로 덮어쓰지 않습니다.
        with self.condition:
            if not self.stopped:
                self._pending_final = (trigger_id, monotonic() + FINAL_FRAME_TIMEOUT_SECONDS)

    def final_frame(self, trigger_id: str) -> bytes | None:
        with self.condition:
            pending = self._pending_final
            if pending is not None and pending[0] == trigger_id:
                self.condition.wait_for(
                    lambda: self.stopped or self._pending_final != pending,
                    timeout=max(0.0, pending[1] - monotonic()),
                )
            if self._final_frame is not None and self._final_frame[0] == trigger_id:
                return self._final_frame[1]
            return None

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


@contextmanager
def camera_frames() -> Iterator[LatestFrame]:
    # Raspberry Pi OS 시스템 패키지이며 일반 개발 PC에는 설치되지 않습니다.
    import cv2  # pyright: ignore[reportMissingImports]

    device = os.getenv("CAMERA_DEVICE", "/dev/video0")
    camera = cv2.VideoCapture(device, cv2.CAP_V4L2)
    output = LatestFrame()
    stopped = Event()
    worker: Thread | None = None
    raw_mjpeg = False

    def publish_frame() -> None:
        nonlocal raw_mjpeg
        ok, frame = camera.read()
        if raw_mjpeg:
            if ok and frame is not None:
                jpeg = frame.tobytes()
                # 독립 JPEG를 그대로 전송하여 색상 변환과 재압축을 줄입니다.
                if jpeg.startswith(b"\xff\xd8") and jpeg.endswith(b"\xff\xd9") and b"\xff\xc4" in jpeg:
                    output.write(jpeg)
                    return
            # 일부 MJPEG 웹캠은 독립 JPEG에 필요한 허프만 테이블 등을 생략합니다.
            logger.warning("원본 MJPEG 직접 송출을 지원하지 않아 JPEG 인코딩으로 전환합니다.")
            raw_mjpeg = False
            if not camera.set(cv2.CAP_PROP_CONVERT_RGB, 1):
                raise RuntimeError("웹캠의 색상 변환을 복구할 수 없습니다.")
            ok, frame = camera.read()
        if not ok or frame is None:
            raise RuntimeError(f"웹캠에서 프레임을 읽을 수 없습니다: {device}")
        ok, jpeg = cv2.imencode(".jpg", frame)
        if not ok:
            raise RuntimeError("웹캠 프레임을 JPEG로 인코딩할 수 없습니다.")
        output.write(jpeg.tobytes())

    def capture() -> None:
        try:
            while not stopped.is_set():
                publish_frame()
        except Exception:
            logger.exception("웹캠 영상 송출이 중단되었습니다.")
        finally:
            output.stop()
            camera.release()

    try:
        if not camera.isOpened():
            raise RuntimeError(f"USB 웹캠을 열 수 없습니다: {device}")
        # MJPG 입력으로 USB 대역폭을 줄이고, 웹캠이 협상한 해상도와 FPS를 사용합니다.
        mjpg = cv2.VideoWriter_fourcc(*"MJPG")
        camera.set(cv2.CAP_PROP_FOURCC, mjpg)
        camera.set(cv2.CAP_PROP_FRAME_WIDTH, WIDTH)
        camera.set(cv2.CAP_PROP_FRAME_HEIGHT, HEIGHT)
        camera.set(cv2.CAP_PROP_FPS, TARGET_FPS)
        camera.set(cv2.CAP_PROP_BUFFERSIZE, 1)
        camera.set(cv2.CAP_PROP_AUTOFOCUS, 0)
        camera.set(cv2.CAP_PROP_FOCUS, 40)
        # 실제로 MJPG가 협상된 경우에만 압축된 원본 프레임을 요청합니다.
        raw_mjpeg = camera.get(cv2.CAP_PROP_FOURCC) == mjpg and camera.set(cv2.CAP_PROP_CONVERT_RGB, 0)
        publish_frame()
        if raw_mjpeg:
            logger.info("USB 웹캠 원본 MJPEG 직접 송출")
        if camera.get(cv2.CAP_PROP_AUTOFOCUS) == 1:
            logger.info("USB 웹캠 연속 자동 초점 활성화")
        elif camera.get(cv2.CAP_PROP_AUTOFOCUS) == 0:
            logger.info(f"USB 웹캠 연속 자동 초점 비활성화 (초점: {camera.get(cv2.CAP_PROP_FOCUS)})")
        else:
            logger.warning("USB 웹캠의 자동 초점 활성화 상태를 확인할 수 없습니다.")
        logger.info(
            "USB 웹캠 연결: %s, %.0fx%.0f, %.1f fps",
            device,
            camera.get(cv2.CAP_PROP_FRAME_WIDTH),
            camera.get(cv2.CAP_PROP_FRAME_HEIGHT),
            camera.get(cv2.CAP_PROP_FPS),
        )
        # 캡처 스레드 하나가 모든 MJPEG 연결에 최신 프레임을 공유합니다.
        worker = Thread(target=capture, name="webcam-capture")
        worker.start()
        yield output
    finally:
        stopped.set()
        output.stop()
        if worker is not None and worker.ident is not None:
            worker.join()
        else:
            camera.release()
        output.close()


@router.get("/video")
def video(request: Request) -> StreamingResponse:
    return StreamingResponse(
        request.app.state.frames.frames(),
        media_type="multipart/x-mixed-replace; boundary=frame",
        headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"},
    )


@router.get("/recognition/{trigger_id}/final-frame")
def recognition_final_frame(trigger_id: str, request: Request) -> Response:
    frames: LatestFrame = request.app.state.frames
    jpeg = frames.final_frame(trigger_id)
    headers = {"Cache-Control": "no-store"}
    if jpeg is None:
        raise HTTPException(status_code=404, detail="마지막 인식 프레임을 사용할 수 없습니다.", headers=headers)
    return Response(content=jpeg, media_type="image/jpeg", headers=headers)
