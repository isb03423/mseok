import json
from datetime import datetime
from email.message import Message
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
from pathlib import Path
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


def wait_until(predicate, timeout: float = 3.0) -> None:
    deadline = monotonic() + timeout
    while not predicate() and monotonic() < deadline:
        sleep(0.01)
    assert predicate()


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
    detection = live_plate.LivePlateDetection(Mock(), CameraStream("http://example.test/video"))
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
    reading = live_plate.SensorReading(0.20, first, "COLLECTING")
    calls = []
    stored = []
    attempts = []
    captures = []
    storage_started = Event()
    allow_storage = Event()
    final_at = datetime.fromisoformat("2025-01-01T09:00:00+09:00")

    def read_trigger(url: str, stop: Event):
        assert url == "http://example.test/distance/stream"
        while not stop.wait(0.02):
            yield reading

    def final_frame(source: str, trigger_id: str) -> bytes:
        assert source == "http://example.test/video"
        captures.append(trigger_id)
        return b"first-final" if trigger_id == first else b"second-only"

    class Inference:
        def annotate(self, jpeg: bytes) -> bytes:
            return jpeg

        def recognize(self, jpeg: bytes) -> dict:
            calls.append(jpeg)
            preferred = jpeg in {b"first-b", b"first-final"}
            return {
                "plateNumber": "00나0000" if preferred else "00가0000",
                "status": "SUCCESS",
                "detectionConfidence": 0.95,
                "ocrConfidence": 0.98 if preferred else 0.85,
            }

    def provider(name: str, path: str, _: str, body: bytes, *, service_key=None) -> dict:
        assert path == "/internal/plate-events"
        assert name == "BACKEND" and service_key == "local-test-only"
        payload = json.loads(body)
        attempts.append(payload)
        if len(attempts) == 1:
            raise HTTPException(502, "temporary backend failure")
        if payload["eventKey"].endswith(first):
            storage_started.set()
            assert allow_storage.wait(5)
        stored.append(payload)
        return {"data": {"eventId": len(stored)}}

    monkeypatch.setattr(main, "load_plate_inference", Inference)
    monkeypatch.setattr(live_plate, "sensor_events", read_trigger)
    monkeypatch.setattr(live_plate, "provider_call", provider)
    monkeypatch.setattr(live_plate, "fetch_final_frame", final_frame)
    with TestClient(app) as client:
        relay = app.state.camera_stream
        detection = app.state.live_plate_detection
        path = f"/internal/cameras/{relay.camera_id}/plate-recognitions"
        headers = {"X-Service-Key": "local-test-only"}

        def change_sensor(sample: live_plate.SensorReading) -> None:
            nonlocal reading
            reading = sample
            wait_until(lambda: detection.sensor_snapshot[2] == sample)

        def offer_and_wait(jpeg: bytes, count: int) -> None:
            relay.on_jpeg(jpeg)
            wait_until(lambda: len(calls) == count)

        try:
            wait_until(lambda: relay.status()["recognitionTriggerId"] == first)
            assert not calls and not stored
            assert relay.status()["recognitionReady"] is False
            assert client.post(path, headers=headers, json={"triggerId": first}).json()["data"] == {"status": "BUSY"}
            offer_and_wait(b"first-a1", 1)
            relay.on_jpeg(b"first-a1")  # 같은 JPEG 재전송
            sleep(0.07)
            assert len(calls) == 1
            offer_and_wait(b"first-a2", 2)

            change_sensor(live_plate.SensorReading(0.21, first, "PAUSED"))
            relay.on_jpeg(b"paused")
            sleep(0.07)
            assert len(calls) == 2
            change_sensor(live_plate.SensorReading(0.10, first, "COLLECTING"))
            offer_and_wait(b"first-b", 3)
            assert not stored and not captures

            # 마지막 촬영으로 두 번호가 2회씩 동률이 되고 OCR 신뢰도가 높은 번호가 선택됩니다.
            change_sensor(live_plate.SensorReading(0.09, first, "FINAL", final_at))
            assert storage_started.wait(3)
            assert not stored and relay.status()["recognitionReady"] is False
            assert calls == [b"first-a1", b"first-a2", b"first-b", b"first-final"]
            assert captures == [first]
            assert attempts[0] == attempts[1]
            assert attempts[0]["plateNumber"] == "00나0000"
            assert attempts[0]["detectedAt"] == final_at.isoformat()

            # 저장 지연 중에도 새 감지의 OCR은 계속되고 이전 차량 집계는 섞이지 않습니다.
            change_sensor(live_plate.SensorReading(0.15, second, "COLLECTING"))
            offer_and_wait(b"second-only", 5)
            change_sensor(live_plate.SensorReading(0.09, second, "FINAL", final_at))
            wait_until(lambda: captures == [first, second])
            allow_storage.set()
            wait_until(lambda: len(stored) == 2 and relay.status()["recognitionReady"])
            assert calls == [b"first-a1", b"first-a2", b"first-b", b"first-final", b"second-only"]
            assert stored[1]["plateNumber"] == "00가0000"
            assert stored[1]["eventKey"] == f"ultrasonic-{relay.camera_id}-{second}"
            assert stored[0]["eventKey"] == f"ultrasonic-{relay.camera_id}-{first}"
            assert stored[0]["facilityId"] == relay.facility_id
            assert stored[0]["cameraCode"] == relay.camera_code
            assert stored[0]["recognitionResult"] == "SUCCESS"
            assert "confidence" not in stored[0]
            assert stored[0]["detectionConfidence"] == 0.95
            assert stored[0]["ocrConfidence"] == 0.98
            automatic = client.post(path, headers=headers, json={"triggerId": second}).json()["data"]
            assert automatic["plateNumber"] == stored[1]["plateNumber"]
            assert automatic["eventKey"] == stored[1]["eventKey"]
            assert client.post(path, headers=headers, json={"triggerId": second}).json()["data"] == automatic
            assert client.post(path, headers=headers, json={"triggerId": first}).json()["data"] == {
                "status": "TRIGGER_EXPIRED"
            }
            relay.on_jpeg(b"after-final")
            sleep(0.15)
            assert len(attempts) == 3
            assert len(calls) == 5 and captures == [first, second]
        finally:
            allow_storage.set()


def test_sensor_sse_response_requires_valid_trigger_id(monkeypatch: pytest.MonkeyPatch) -> None:
    trigger = "a" * 32
    payloads = [
        {"distanceM": 0.15, "recognitionTriggerId": trigger, "recognitionPhase": "COLLECTING"},
        {"distanceM": 0.15, "recognitionTriggerId": "malformed", "recognitionPhase": "FINAL"},
        {
            "distanceM": 0.09,
            "recognitionTriggerId": trigger,
            "recognitionPhase": "FINAL",
            "recognitionFinalAt": "2025-01-01T00:00:00Z",
        },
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
        live_plate.SensorReading(0.15, trigger, "COLLECTING"),
        live_plate.SensorReading(0.15, None),
        live_plate.SensorReading(0.09, trigger, "FINAL", datetime.fromisoformat("2025-01-01T09:00:00+09:00")),
        live_plate.SensorReading(0.23, None),
        None,
    ]


@pytest.mark.parametrize(
    "phase,distance,expected",
    [
        ("COLLECTING", 0.0999, False),
        ("COLLECTING", 0.10, True),
        ("COLLECTING", 0.20, True),
        ("COLLECTING", 0.2001, False),
        ("PAUSED", 0.15, False),
        (None, 0.15, False),
    ],
)
def test_collection_distance_and_phase(phase: str | None, distance: float, expected: bool) -> None:
    inference = Mock()
    inference.recognize.return_value = {"status": "FAIL"}
    camera = CameraStream("http://example.test/video")
    detection = live_plate.LivePlateDetection(inference, camera)
    detection.update_sensor(live_plate.SensorReading(distance, "a" * 32, phase))
    detection.offer(b"synthetic")
    detection.collect_latest(camera)
    assert inference.recognize.call_count == int(expected)
    assert detection.final_requests.empty()


def test_collection_rejects_stale_sensor_and_frames(monkeypatch: pytest.MonkeyPatch) -> None:
    now = 100.0
    monkeypatch.setattr(live_plate, "monotonic", lambda: now)
    inference = Mock()
    inference.recognize.return_value = {"status": "FAIL"}
    camera = CameraStream("http://example.test/video")
    detection = live_plate.LivePlateDetection(inference, camera)
    sample = live_plate.SensorReading(0.15, "a" * 32, "COLLECTING")
    detection.offer(b"before-trigger")
    now += 0.1
    detection.update_sensor(sample)
    detection.collect_latest(camera)
    now += live_plate.SENSOR_TRIGGER_MAX_AGE_SECONDS + 0.1
    detection.offer(b"sensor-stale")
    detection.collect_latest(camera)
    detection.update_sensor(sample)
    now += live_plate.FRAME_MAX_AGE_SECONDS + 0.1
    detection.update_sensor(sample)
    detection.collect_latest(camera)
    inference.recognize.assert_not_called()
    now += 0.1
    detection.offer(b"fresh")
    detection.collect_latest(camera)
    inference.recognize.assert_called_once_with(b"fresh")


def test_slow_ocr_skips_intermediate_frames_and_secures_final_while_busy(monkeypatch: pytest.MonkeyPatch) -> None:
    started = Event()
    release = Event()
    final_secured = Event()
    calls = []

    def recognize(jpeg: bytes) -> dict:
        calls.append(jpeg)
        if jpeg == b"slow":
            started.set()
            assert release.wait(4)
        return {"status": "FAIL"}

    def fetch_final(_source: str, _trigger_id: str) -> bytes:
        final_secured.set()
        return b"final"

    monkeypatch.setattr(live_plate, "fetch_final_frame", fetch_final)
    inference = Mock()
    inference.recognize.side_effect = recognize
    camera = CameraStream("http://example.test/video")
    detection = live_plate.LivePlateDetection(inference, camera)
    first, second = "a" * 32, "b" * 32
    workers = [
        Thread(target=worker, args=(camera,)) for worker in (detection.run_automatic, detection.run_final_capture)
    ]
    for worker in workers:
        worker.start()
    try:
        detection.update_sensor(live_plate.SensorReading(0.20, first, "COLLECTING"))
        detection.offer(b"slow")
        assert started.wait(2)
        detection.offer(b"intermediate1")
        detection.offer(b"intermediate2")
        detection.update_sensor(live_plate.SensorReading(0.09, first, "FINAL"))
        assert final_secured.wait(2)  # OCR이 끝나기 전에 Pi의 마지막 프레임을 확보합니다.
        wait_until(lambda: not detection.final_frames.empty())
        detection.update_sensor(None)
        detection.update_sensor(live_plate.SensorReading(0.15, second, "COLLECTING"))
        detection.offer(b"second-obsolete")
        detection.offer(b"second-latest")
        release.set()
        wait_until(lambda: len(calls) == 3)
        assert calls == [b"slow", b"final", b"second-latest"]
        assert detection.storage_jobs.get(timeout=2)[1]["eventKey"] == f"ultrasonic-{camera.camera_id}-{first}"
    finally:
        release.set()
        detection.stop.set()
        for worker in workers:
            worker.join(timeout=3)
        assert all(not worker.is_alive() for worker in workers)


@pytest.mark.parametrize(
    "failure,has_vote,expected",
    [
        ("capture", True, "LOW_CONFIDENCE"),
        ("capture", False, "FAIL"),
        ("ocr", True, "LOW_CONFIDENCE"),
        ("ocr", False, "FAIL"),
        ("none", False, "FAIL"),
    ],
)
def test_final_failures_use_existing_votes_or_emit_failure(
    monkeypatch: pytest.MonkeyPatch, failure: str, has_vote: bool, expected: str
) -> None:
    monkeypatch.setattr(live_plate, "RETRY_SECONDS", 0.01)
    inference = Mock()

    def recognize(jpeg: bytes) -> dict:
        if jpeg == b"collect":
            return {
                "status": "LOW_CONFIDENCE",
                "plateNumber": "00가0000",
                "detectionConfidence": 0.7,
                "ocrConfidence": 0.6,
            }
        if failure == "ocr":
            raise RuntimeError("synthetic OCR error")
        return {"status": "FAIL"}

    inference.recognize.side_effect = recognize
    fetch = Mock(side_effect=OSError("capture failed")) if failure == "capture" else Mock(return_value=b"final")
    monkeypatch.setattr(live_plate, "fetch_final_frame", fetch)
    camera = CameraStream("http://example.test/video")
    detection = live_plate.LivePlateDetection(inference, camera)
    trigger = "a" * 32
    if has_vote:
        detection.update_sensor(live_plate.SensorReading(0.15, trigger, "COLLECTING"))
        detection.offer(b"collect")
        detection.collect_latest(camera)
    final = live_plate.SensorReading(0.09, trigger, "FINAL")
    detection.update_sensor(final)
    detection.update_sensor(final)
    detection.update_sensor(None)
    detection.update_sensor(final)
    workers = [
        Thread(target=worker, args=(camera,)) for worker in (detection.run_final_capture, detection.run_automatic)
    ]
    for worker in workers:
        worker.start()
    try:
        _, result = detection.storage_jobs.get(timeout=3)
        assert result["status"] == expected
        assert result["plateNumber"] == ("00가0000" if has_vote else None)
        assert result["eventKey"] == f"ultrasonic-{camera.camera_id}-{trigger}"
        assert fetch.call_count == (live_plate.FINAL_FRAME_ATTEMPTS if failure == "capture" else 1)
        assert inference.recognize.call_count == int(has_vote) + int(failure != "capture")
        assert detection.final_requests.empty() and detection.final_frames.empty() and detection.storage_jobs.empty()
    finally:
        detection.stop.set()
        for worker in workers:
            worker.join(timeout=3)


def test_vote_count_precedes_confidence() -> None:
    cycle = live_plate.RecognitionCycle("a" * 32, 1521)
    for plate, ocr, detection in [("00가0000", 0.6, 0.7), ("00나0000", 0.99, 0.99), ("00가0000", 0.7, 0.8)]:
        cycle.record(
            {"status": "LOW_CONFIDENCE", "plateNumber": plate, "ocrConfidence": ocr, "detectionConfidence": detection}
        )
    result = cycle.select("event")
    assert result["plateNumber"] == "00가0000"
    assert result["ocrConfidence"] == 0.7
    assert result["detectionConfidence"] == 0.8


def test_final_capture_retries_and_recovers_after_collecting_ocr_error(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(live_plate, "RETRY_SECONDS", 0.01)
    fetch = Mock(side_effect=[OSError("final frame pending"), b"final"])
    monkeypatch.setattr(live_plate, "fetch_final_frame", fetch)
    inference = Mock()
    inference.recognize.side_effect = [
        RuntimeError("synthetic collecting OCR error"),
        {"status": "LOW_CONFIDENCE", "plateNumber": "00가0000", "ocrConfidence": 0.7, "detectionConfidence": 0.5},
        {"status": "LOW_CONFIDENCE", "plateNumber": "00나0000", "ocrConfidence": 0.7, "detectionConfidence": 0.9},
    ]
    camera = CameraStream("http://example.test/video")
    detection = live_plate.LivePlateDetection(inference, CameraStream("http://example.test/video"))
    trigger = "a" * 32
    detection.update_sensor(live_plate.SensorReading(0.20, trigger, "COLLECTING"))
    detection.offer(b"ocr-error")
    detection.collect_latest(camera)
    detection.offer(b"ocr-error")
    detection.collect_latest(camera)
    detection.offer(b"collected")
    detection.collect_latest(camera)
    detection.update_sensor(live_plate.SensorReading(0.09, trigger, "FINAL"))
    workers = [
        Thread(target=worker, args=(camera,)) for worker in (detection.run_final_capture, detection.run_automatic)
    ]
    for worker in workers:
        worker.start()
    try:
        _, result = detection.storage_jobs.get(timeout=3)
        assert fetch.call_count == 2
        assert [call.args[0] for call in inference.recognize.call_args_list] == [b"ocr-error", b"collected", b"final"]
        assert result["plateNumber"] == "00나0000"  # 횟수와 OCR 신뢰도가 같으면 탐지 신뢰도로 결정합니다.
        assert result["status"] == "LOW_CONFIDENCE"
    finally:
        detection.stop.set()
        for worker in workers:
            worker.join(timeout=3)


@pytest.mark.parametrize(
    "content_type,jpeg,valid",
    [
        ("image/jpeg", b"\xff\xd8synthetic\xff\xd9", True),
        ("application/json", b"\xff\xd8synthetic\xff\xd9", False),
        ("image/jpeg", b"\xff\xd8corrupt", False),
        ("image/jpeg", b"\xff\xd8" + b"x" * live_plate.MAX_MJPEG_PART_BYTES + b"\xff\xd9", False),
    ],
)
def test_final_frame_response_validation(
    monkeypatch: pytest.MonkeyPatch, content_type: str, jpeg: bytes, valid: bool
) -> None:
    trigger = "a" * 32

    def open_frame(request: Request, timeout: float) -> BytesIO:
        assert request.full_url == f"http://example.test/recognition/{trigger}/final-frame"
        assert request.get_method() == "GET"
        assert request.get_header("Accept") == "image/jpeg"
        assert timeout == live_plate.CAMERA_READ_TIMEOUT
        response = BytesIO(jpeg)
        response.headers = Message()  # type: ignore[attr-defined]
        response.headers["Content-Type"] = content_type  # type: ignore[attr-defined]
        return response

    monkeypatch.setattr(field.provider_opener, "open", open_frame)
    if valid:
        assert live_plate.fetch_final_frame("http://example.test/video", trigger) == jpeg
    else:
        with pytest.raises(ValueError):
            live_plate.fetch_final_frame("http://example.test/video", trigger)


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

    detection = live_plate.LivePlateDetection(object(), CameraStream("http://example.test/video"))  # type: ignore[arg-type]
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


def test_facility_switch_keeps_active_trigger(monkeypatch: pytest.MonkeyPatch, tmp_path: Path) -> None:
    facility_file = tmp_path / "facility"
    monkeypatch.setenv("CAMERA_FACILITY_FILE", str(facility_file))
    camera = CameraStream("http://example.test/video")
    camera.facility_id = 1521
    detection = live_plate.LivePlateDetection(Mock(), camera)
    sample = live_plate.SensorReading(0.20, "a" * 32, "COLLECTING")
    detection.update_sensor(sample)
    facility_file.write_text("3585", encoding="ascii")
    detection.update_sensor(sample)
    assert detection.cycle and detection.cycle.facility_id == 1521
    detection.update_sensor(live_plate.SensorReading(0.20, "b" * 32, "COLLECTING"))
    assert detection.cycle and detection.cycle.facility_id == 3585
