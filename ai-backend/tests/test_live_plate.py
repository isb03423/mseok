import json
from email.message import Message
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
from threading import Event, Thread
from time import monotonic, sleep
from unittest.mock import Mock
from urllib.request import Request

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient

from app import field, live_plate, main
from app.camera_stream import PLAYBACK_IDLE_SECONDS, CameraStream, MjpegFrames
from app.main import app


def test_mjpeg_sampler_only_submits_a_complete_frame_across_chunks() -> None:
    sampler = MjpegFrames("frame")
    seen = []
    jpeg = b"\xff\xd8test\xff\xd9"
    sampler.offer(b"--fra", seen.append)
    sampler.offer(b"me\r\nContent-Type: image/jpeg\r\n\r\n" + jpeg + b"\r\n--fr", seen.append)
    assert not seen
    sampler.offer(b"ame\r\n", seen.append)
    assert seen == [jpeg]


def test_video_stall_status_uses_playback_idle_timeout(monkeypatch: pytest.MonkeyPatch) -> None:
    now = 100.0
    monkeypatch.setattr(live_plate, "monotonic", lambda: now)
    detection = live_plate.LivePlateDetection(Mock())
    assert detection.status()["videoStalled"] is True
    detection.processed = (now, b"jpeg")
    assert detection.status()["videoStalled"] is False
    now += PLAYBACK_IDLE_SECONDS
    assert detection.status()["videoStalled"] is True
    detection.processed = (now, b"jpeg")
    assert detection.status()["videoStalled"] is False


def test_camera_ocr_only_runs_on_authorized_request_and_uses_fresh_frame(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    monkeypatch.setenv("CAMERA_SOURCE_URL", "http://example.test/video")
    monkeypatch.setattr(live_plate, "sensor_events", lambda _, stop: iter(()))
    calls = []
    detected = Event()
    now = 100.0
    monkeypatch.setattr(live_plate, "monotonic", lambda: now)

    class Inference:
        def annotate(self, jpeg: bytes) -> bytes:
            detected.set()
            return jpeg

        def recognize(self, jpeg: bytes) -> dict:
            calls.append(jpeg)
            return {
                "plateNumber": "00가0000",
                "status": "LOW_CONFIDENCE",
                "detectionConfidence": 0.93,
                "ocrConfidence": 0.52,
            }

    monkeypatch.setattr(main, "load_plate_inference", Inference)
    monkeypatch.setattr(live_plate, "capture_frames", lambda _camera, stop: stop.wait())
    with TestClient(app) as client:
        camera = app.state.camera_stream
        path = f"/internal/cameras/{camera.camera_id}/plate-recognitions"
        headers = {"X-Service-Key": "local-test-only"}
        assert client.post(path).status_code == 401
        assert client.post(path, headers=headers).json()["data"] == {"status": "NO_FRAME"}
        camera.on_jpeg(b"first.jpg")
        assert detected.wait(2)
        camera.on_jpeg(b"current.jpg")
        assert calls == []
        wrong_camera = f"/internal/cameras/{camera.camera_id + 1}/plate-recognitions"
        assert client.post(wrong_camera, headers=headers).status_code == 404
        with app.state.live_plate_detection.ocr_lock:
            assert client.post(path, headers=headers).json()["data"] == {"status": "BUSY"}
        response = client.post(path, headers=headers)
        assert response.status_code == 200
        data = response.json()["data"]
        assert data["status"] == "LOW_CONFIDENCE"
        assert data["plateNumber"] == "00가0000"
        assert "confidence" not in data
        assert data["detectionConfidence"] == 0.93
        assert data["ocrConfidence"] == 0.52
        assert data["eventKey"] == client.post(path, headers=headers).json()["data"]["eventKey"]
        assert calls == [b"current.jpg"] * 2
        now += 2.0
        assert client.post(path, headers=headers).json()["data"] == {"status": "NO_FRAME"}
        assert len(calls) == 2


def test_ultrasonic_trigger_recognizes_and_retries_storage_without_browser(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    monkeypatch.setenv("CAMERA_SOURCE_URL", "http://example.test/video")
    monkeypatch.setenv("BACKEND_BASE_URL", "http://example.test/backend")
    monkeypatch.setattr(live_plate, "RETRY_SECONDS", 0.01)
    monkeypatch.setattr(live_plate, "capture_frames", lambda _camera, stop: stop.wait())
    first = "1" * 32
    second = "2" * 32
    trigger_id: str | None = first
    calls = []
    stored = []
    attempts = []

    def read_trigger(url: str, stop: Event):
        assert url == "http://example.test/distance/stream"
        while not stop.wait(0.02):
            yield live_plate.SensorReading(0.15, trigger_id) if trigger_id else None

    class Inference:
        def annotate(self, jpeg: bytes) -> bytes:
            return jpeg

        def recognize(self, jpeg: bytes) -> dict:
            calls.append(jpeg)
            return {
                "plateNumber": "00가0000",
                "status": "SUCCESS",
                "detectionConfidence": 0.95,
                "ocrConfidence": 0.98,
            }

    def provider(name: str, path: str, _: str, body: bytes, *, service_key=None) -> dict:
        assert path == "/internal/plate-events"
        assert name == "BACKEND" and service_key == "local-test-only"
        payload = json.loads(body)
        attempts.append(payload)
        if len(attempts) == 1:
            raise HTTPException(502, "temporary backend failure")
        stored.append(payload)
        return {"data": {"eventId": len(stored)}}

    monkeypatch.setattr(main, "load_plate_inference", Inference)
    monkeypatch.setattr(live_plate, "sensor_events", read_trigger)
    monkeypatch.setattr(live_plate, "provider_call", provider)
    with TestClient(app) as client:
        relay = app.state.camera_stream
        path = f"/internal/cameras/{relay.camera_id}/plate-recognitions"
        headers = {"X-Service-Key": "local-test-only"}

        def wait_for_stored(count: int) -> None:
            deadline = monotonic() + 2
            while len(stored) < count and monotonic() < deadline:
                sleep(0.01)
            assert len(stored) == count

        sleep(0.2)
        assert not calls and not stored
        assert relay.status()["recognitionTriggerId"] == first
        assert relay.status()["recognitionReady"] is False
        assert client.post(path, headers=headers, json={"triggerId": first}).json()["data"] == {"status": "BUSY"}
        relay.on_jpeg(b"synthetic-first")
        wait_for_stored(1)
        assert relay.status()["ultrasonic"] == {"status": "AVAILABLE", "distanceM": 0.15, "detected": True}
        assert relay.status()["recognitionReady"] is True
        automatic = client.post(path, headers=headers, json={"triggerId": first}).json()["data"]
        assert automatic["status"] == "SUCCESS"
        assert automatic["plateNumber"] == stored[0]["plateNumber"]
        assert automatic["eventKey"] == stored[0]["eventKey"]
        assert client.post(path, headers=headers, json={"triggerId": first}).json()["data"] == automatic
        assert stored[0]["eventKey"] == f"ultrasonic-{relay.camera_id}-{first}"
        assert stored[0]["facilityId"] == relay.facility_id
        assert stored[0]["cameraCode"] == relay.camera_code
        assert stored[0]["recognitionResult"] == "SUCCESS"
        assert "confidence" not in stored[0]
        assert automatic["detectionConfidence"] == stored[0]["detectionConfidence"] == 0.95
        assert automatic["ocrConfidence"] == stored[0]["ocrConfidence"] == 0.98
        assert attempts[0] == attempts[1]
        relay.on_jpeg(b"synthetic-next-frame")
        sleep(0.3)
        assert len(stored) == 1
        assert calls == [b"synthetic-first"]

        trigger_id = second
        wait_for_stored(2)
        assert stored[1]["eventKey"] == f"ultrasonic-{relay.camera_id}-{second}"
        assert client.post(path, headers=headers, json={"triggerId": first}).json()["data"] == {
            "status": "TRIGGER_EXPIRED"
        }
        assert len(calls) == 2


def test_sensor_sse_response_requires_valid_trigger_id(monkeypatch: pytest.MonkeyPatch) -> None:
    trigger = "a" * 32
    payloads = [
        {"distanceM": 0.15, "recognitionTriggerId": trigger},
        {"distanceM": 0.15, "recognitionTriggerId": "malformed"},
        {"distanceM": 0.23, "recognitionTriggerId": None},
        None,
    ]

    def open_sensor(request: Request, timeout: float) -> BytesIO:
        assert request.full_url == "http://example.test/distance/stream"
        assert timeout == live_plate.SENSOR_TIMEOUT_SECONDS
        assert request.get_header("Accept") == "text/event-stream"
        response = BytesIO(b"".join(f"data: {json.dumps(payload)}\n\n".encode() for payload in payloads))
        response.headers = Message()  # type: ignore[attr-defined]
        response.headers["Content-Type"] = "text/event-stream"  # type: ignore[attr-defined]
        return response

    monkeypatch.setattr(field.provider_opener, "open", open_sensor)
    assert list(live_plate.sensor_events("http://example.test/distance/stream", Event())) == [
        live_plate.SensorReading(0.15, trigger),
        live_plate.SensorReading(0.15, None),
        live_plate.SensorReading(0.23, None),
        None,
    ]


def test_sensor_stream_reconnects_after_chunked_http_disconnect(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(live_plate, "SENSOR_TIMEOUT_SECONDS", 2.0)
    monkeypatch.setattr(live_plate, "RETRY_SECONDS", 0.2)
    disconnect = Event()
    finish = Event()
    requests = []

    class Sensor(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def do_GET(self) -> None:
            requests.append(self.path)
            first = len(requests) == 1
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Transfer-Encoding", "chunked")
            self.end_headers()
            data = json.dumps({"distanceM": 0.25 if first else 0.30})
            event = f"data: {data}\n\n".encode()
            # 한 이벤트를 여러 HTTP 청크로 전송합니다.
            for chunk in (event[:5], event[5:]):
                self.wfile.write(f"{len(chunk):x}\r\n".encode() + chunk + b"\r\n")
                self.wfile.flush()
            (disconnect if first else finish).wait(2)
            self.wfile.write(b"0\r\n\r\n")
            self.wfile.flush()
            self.close_connection = True

    def wait_for_status(expected: str, distance: float | None) -> None:
        deadline = monotonic() + 3
        while monotonic() < deadline:
            _, status, reading = detection.sensor_snapshot
            if status == expected and (reading.distance_m if reading else None) == distance:
                return
            sleep(0.01)
        pytest.fail(f"Expected sensor state {expected}")

    detection = live_plate.LivePlateDetection(object())  # type: ignore[arg-type]
    with ThreadingHTTPServer(("127.0.0.1", 0), Sensor) as server:
        http_worker = Thread(target=server.serve_forever, daemon=True)
        http_worker.start()
        subscriber = Thread(
            target=detection.run_sensor,
            args=(f"http://127.0.0.1:{server.server_port}/distance/stream",),
        )
        subscriber.start()
        try:
            wait_for_status("AVAILABLE", 0.25)
            assert requests == ["/distance/stream"]
            disconnect.set()
            wait_for_status("OFFLINE", None)
            wait_for_status("AVAILABLE", 0.30)
            assert requests == ["/distance/stream", "/distance/stream"]
        finally:
            detection.stop.set()
            disconnect.set()
            finish.set()
            subscriber.join(timeout=3)
            server.shutdown()
            http_worker.join(timeout=2)
        assert not subscriber.is_alive()


def test_detection_skips_old_frames_and_recovers_after_failure(monkeypatch: pytest.MonkeyPatch) -> None:
    failed = Event()
    release = Event()
    ready = Event()
    calls = []

    class Inference:
        def annotate(self, jpeg: bytes) -> bytes:
            calls.append(jpeg)
            if jpeg == b"first":
                failed.set()
                release.wait(2)
                raise RuntimeError("inference failed")
            ready.set()
            return b"annotated-" + jpeg

    monkeypatch.setattr(live_plate, "capture_frames", lambda _camera, stop: stop.wait())
    camera = CameraStream("http://example.test/video")
    with live_plate.live_plate_detection(camera, Inference()):  # type: ignore[arg-type]
        try:
            camera.receive(b"first")
            assert failed.wait(2)
            camera.receive(b"skipped")
            camera.receive(b"newest")
            release.set()
            assert ready.wait(2)
            assert camera.processed_frame is not None
            deadline = monotonic() + 2
            while camera.processed_frame() is None and monotonic() < deadline:
                sleep(0.01)
            processed = camera.processed_frame()
            assert processed is not None and processed[1] == b"annotated-newest"
            assert camera.session()["annotated"] is True
        finally:
            release.set()
    assert calls == [b"first", b"newest"]
