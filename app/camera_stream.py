"""라즈베리파이 JPEG 수신과 AI 처리 영상 재생 세션을 관리한다."""

import asyncio
import hmac
import json
import logging
import os
import re
import secrets
from collections.abc import AsyncIterator, Callable, Iterator
from contextlib import closing, contextmanager
from datetime import datetime, timedelta, timezone
from http.client import HTTPConnection, HTTPResponse, HTTPSConnection
from http.client import HTTPException as UpstreamHttpError
from pathlib import Path
from threading import Event
from time import monotonic, time
from urllib.parse import urlsplit, urlunsplit

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import JSONResponse, StreamingResponse

MJPEG_STREAM = "live.mjpg"
MJPEG_MEDIA_TYPE = "multipart/x-mixed-replace"
CAMERA_READ_TIMEOUT = 3
CAMERA_CHUNK_BYTES = 64 * 1024
MAX_MJPEG_PART_BYTES = 4 * 1024 * 1024
PROCESSED_FRAME_MAX_AGE_SECONDS = 3.0
PLAYBACK_IDLE_SECONDS = 6.0
SESSION_SECONDS = 600
STATUS_STREAM_INTERVAL_SECONDS = 0.15
KST = timezone(timedelta(hours=9))
LOG = logging.getLogger(__name__)
router = APIRouter()


class CameraStream:
    def __init__(self, source: str) -> None:
        self.source = source
        self.facility_id = _positive_id("FACILITY_ID")
        self.camera_id = _positive_id("CAMERA_ID")
        self.camera_code = _camera_setting("CAMERA_CODE", "pi-camera")
        self.playback_base = _camera_setting("PLAYBACK_BASE_URL", "http://127.0.0.1:8090").rstrip("/")
        _validate_url(self.playback_base, "CAMERA_PLAYBACK_BASE_URL")
        self.signing_key = secrets.token_bytes(32)
        self.on_jpeg: Callable[[bytes], None] | None = None
        self.status: Callable[[], dict[str, object]] | None = None
        self.processed_frame: Callable[[], tuple[float, bytes] | None] | None = None
        self.received_at: float | None = None

    @property
    def facility_id(self) -> int:
        # Docker 데모는 시설 조회와 새 감지 시점에만 전환 파일을 읽는다.
        if path := os.getenv("CAMERA_FACILITY_FILE"):
            try:
                value = Path(path).read_text(encoding="ascii").strip()
            except FileNotFoundError:
                return self._facility_id
            if not value.isdecimal() or int(value) <= 0:
                raise ValueError("시설 ID를 확인하세요.")
            return int(value)
        return self._facility_id

    @facility_id.setter
    def facility_id(self, value: int) -> None:
        self._facility_id = value

    def is_online(self) -> bool:
        return self.received_at is not None and monotonic() - self.received_at < CAMERA_READ_TIMEOUT

    def receive(self, jpeg: bytes) -> None:
        self.received_at = monotonic()
        if self.on_jpeg is not None:
            self.on_jpeg(jpeg)

    def camera(self) -> dict[str, object]:
        return {
            "cameraId": self.camera_id,
            "cameraCode": self.camera_code,
            "cameraName": "라즈베리파이 카메라",
            "status": "ONLINE" if self.is_online() else "OFFLINE",
            "streamType": "MJPEG",
        }

    def session(self) -> dict[str, object]:
        processed = self.processed_frame() if self.processed_frame is not None else None
        if not self.is_online() or processed is None or monotonic() - processed[0] >= PROCESSED_FRAME_MAX_AGE_SECONDS:
            raise HTTPException(503, "카메라 영상이 아직 준비되지 않았습니다.")
        expires = int(time()) + SESSION_SECONDS
        session_id = secrets.token_urlsafe(18)
        payload = f"{expires}.{session_id}"
        token = f"{payload}.{self._signature(payload)}"
        playback = f"{self.playback_base}/camera-playback/{token}"
        session: dict[str, object] = {
            "sessionId": session_id,
            "playbackUrl": f"{playback}/{MJPEG_STREAM}",
            "expiresAt": datetime.fromtimestamp(expires, KST).isoformat(),
            "annotated": True,
        }
        if self.status is not None:
            session["overlayUrl"] = f"{playback}/detections.sse"
        return session

    def can_play(self, token: str) -> bool:
        match = re.fullmatch(r"([0-9]{1,12})\.([\w-]{24})\.([0-9a-f]{64})", token, re.ASCII)
        if match is None:
            return False
        expires, session_id, signature = match.groups()
        return int(expires) > time() and hmac.compare_digest(self._signature(f"{expires}.{session_id}"), signature)

    def _signature(self, payload: str) -> str:
        return hmac.digest(self.signing_key, payload.encode(), "sha256").hex()


def _camera_setting(name: str, default: str = "") -> str:
    # Existing local .env files remain usable while migrating to CAMERA_* settings.
    new_name = name if name.startswith("CAMERA_") else f"CAMERA_{name}"
    return os.getenv(new_name, os.getenv(f"CAMERA_RELAY_{name}", default))


def _positive_id(name: str) -> int:
    value = int(_camera_setting(name, "1"))
    if value < 1:
        raise ValueError(f"{name} must be positive")
    return value


def _validate_url(value: str, name: str) -> None:
    url = urlsplit(value)
    if url.scheme not in {"http", "https"} or not url.hostname or url.fragment:
        raise ValueError(f"{name} must be an HTTP(S) URL")
    if name == "CAMERA_PLAYBACK_BASE_URL" and (url.username or url.password or url.query):
        raise ValueError(f"{name} must not include credentials or a query")


@contextmanager
def _open_mjpeg(source: str) -> Iterator[tuple[HTTPResponse, str]]:
    url = urlsplit(source)
    if url.hostname is None:
        raise OSError("Camera host is missing")
    connection_type = HTTPSConnection if url.scheme == "https" else HTTPConnection
    with closing(connection_type(url.hostname, url.port, timeout=CAMERA_READ_TIMEOUT)) as connection:
        path = urlunsplit(("", "", url.path or "/", url.query, ""))
        connection.request("GET", path)
        with connection.getresponse() as response:
            boundary = response.headers.get_param("boundary")
            if (
                response.status != 200
                or response.headers.get_content_type() != MJPEG_MEDIA_TYPE
                or not isinstance(boundary, str)
                or not re.fullmatch(r"[0-9A-Za-z'()+_,./:=? -]{1,70}", boundary)
                or boundary.endswith(" ")
            ):
                raise OSError("Camera returned an invalid MJPEG response")
            yield response, f'{MJPEG_MEDIA_TYPE}; boundary="{boundary}"'


class MjpegFrames:
    def __init__(self, boundary: str) -> None:
        self.mark = b"\r\n--" + boundary.encode("ascii")
        self.pending = bytearray(b"\r\n")

    def offer(self, chunk: bytes, on_jpeg: Callable[[bytes], None]) -> None:
        self.pending.extend(chunk)
        while (start := self.pending.find(self.mark)) >= 0:
            end = self.pending.find(self.mark, start + len(self.mark))
            if end < 0 and len(self.pending) - start <= MAX_MJPEG_PART_BYTES:
                del self.pending[:start]
                return
            if end < 0:
                break
            if end - start <= MAX_MJPEG_PART_BYTES:
                header_end = self.pending.find(b"\r\n\r\n", start, end)
                if header_end >= 0:
                    jpeg = bytes(self.pending[header_end + 4 : end])
                    if jpeg.startswith(b"\xff\xd8") and jpeg.endswith(b"\xff\xd9"):
                        on_jpeg(jpeg)
            del self.pending[:end]
        # 경계 문자가 다음 네트워크 조각에 이어지는 경우를 위해 끝부분만 유지한다.
        del self.pending[: max(0, len(self.pending) - len(self.mark) + 1)]


def capture_frames(camera: CameraStream, stop: Event) -> None:
    """유효한 프레임을 브라우저 영상 재생과 독립적으로 확보한다."""
    warned = False
    while not stop.is_set():
        try:
            with _open_mjpeg(camera.source) as (upstream, _):
                boundary = upstream.headers.get_param("boundary")
                if not isinstance(boundary, str):
                    raise OSError("Missing MJPEG boundary")
                sampler = MjpegFrames(boundary)
                while not stop.is_set() and (chunk := upstream.read1(CAMERA_CHUNK_BYTES)):
                    sampler.offer(chunk, camera.receive)
                    warned = False
        except (OSError, UpstreamHttpError):
            if not warned:
                LOG.warning("카메라 영상에 연결할 수 없습니다. 다시 연결합니다.")
                warned = True
        stop.wait(0.5)


def _stream_mjpeg(camera: CameraStream, token: str) -> StreamingResponse:
    async def chunks() -> AsyncIterator[bytes]:
        expires = int(token.partition(".")[0])
        sent: tuple[float, bytes] | None = None
        last_sent = monotonic()
        while time() < expires and monotonic() - last_sent < PLAYBACK_IDLE_SECONDS:
            frame = camera.processed_frame() if camera.processed_frame is not None else None
            if frame is not None and frame is not sent and monotonic() - frame[0] < PROCESSED_FRAME_MAX_AGE_SECONDS:
                sent = frame
                last_sent = monotonic()
                jpeg = frame[1]
                yield (
                    b"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: "
                    + str(len(jpeg)).encode("ascii")
                    + b"\r\n\r\n"
                    + jpeg
                    + b"\r\n"
                )
            else:
                await asyncio.sleep(0.02)

    return StreamingResponse(
        chunks(),
        media_type=f"{MJPEG_MEDIA_TYPE}; boundary=frame",
        headers={"Cache-Control": "private, no-store", "X-Accel-Buffering": "no"},
    )


def _stream_status(camera: CameraStream, token: str) -> StreamingResponse:
    async def events() -> AsyncIterator[str]:
        expires = int(token.partition(".")[0])
        while time() < expires and camera.status is not None:
            yield f"data: {json.dumps(camera.status())}\n\n"
            await asyncio.sleep(STATUS_STREAM_INTERVAL_SECONDS)
        if time() >= expires:
            yield "event: expired\ndata: {}\n\n"

    return StreamingResponse(
        events(),
        media_type="text/event-stream",
        headers={"Cache-Control": "private, no-store", "X-Accel-Buffering": "no"},
    )


def configured_camera() -> CameraStream | None:
    source = _camera_setting("SOURCE_URL").strip()
    if not source:
        return None
    _validate_url(source, "CAMERA_SOURCE_URL")
    return CameraStream(source)


def get_camera_stream(request: Request) -> CameraStream | None:
    return getattr(request.app.state, "camera_stream", None)


@router.get("/camera-playback/{token}/{filename}", include_in_schema=False)
def playback(request: Request, token: str, filename: str) -> Response:
    camera = get_camera_stream(request)
    if camera is None or not camera.can_play(token):
        raise HTTPException(404, "재생 주소가 만료되었거나 올바르지 않습니다.")
    if filename == "detections.json" and camera.status is not None:
        return JSONResponse(camera.status(), headers={"Cache-Control": "private, no-store"})
    if filename == "detections.sse" and camera.status is not None:
        return _stream_status(camera, token)
    if filename != MJPEG_STREAM or camera.processed_frame is None:
        raise HTTPException(404, "영상 파일이 없습니다.")
    return _stream_mjpeg(camera, token)
