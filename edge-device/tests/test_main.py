from contextlib import contextmanager
from itertools import count
from time import sleep
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

import pytest
from fastapi.testclient import TestClient

from app.camera import HEIGHT, TARGET_FPS, WIDTH, camera_frames
from app.main import app
from app.ultrasonic import UltrasonicReadings


@pytest.fixture
def webcam():
    device = MagicMock()
    device.isOpened.return_value = True
    reads = count()

    def read():
        if next(reads):
            sleep(0.05)
        return True, object()

    device.read.side_effect = read
    cv2 = MagicMock()
    cv2.VideoCapture.return_value = device
    device.get.side_effect = lambda property_id: 1.0 if property_id == cv2.CAP_PROP_AUTOFOCUS else 30.0
    cv2.imencode.return_value = (True, SimpleNamespace(tobytes=lambda: b"synthetic-jpeg"))
    with patch.dict("sys.modules", {"cv2": cv2}), patch("app.camera.FRAME_TIMEOUT_SECONDS", 0):
        yield cv2


def test_both_routes_share_one_server_and_release_hardware(webcam: MagicMock) -> None:
    sensor_closed = False

    @contextmanager
    def sensor_context(request_final_frame):
        nonlocal sensor_closed
        readings = UltrasonicReadings(request_final_frame)
        try:
            yield readings
        finally:
            sensor_closed = True

    with (
        patch.dict("os.environ", {"CAMERA_DEVICE": "/dev/video2"}),
        patch("app.main.ultrasonic_readings", sensor_context),
        TestClient(app) as client,
    ):
        readings: UltrasonicReadings = app.state.ultrasonic
        home = client.get("/")
        assert home.status_code == 200
        assert "Raspberry Pi 5 Webcam" in home.text
        assert "/video" in home.text
        assert "/distance" in home.text
        assert {"/video", "/distance"}.issubset(client.get("/openapi.json").json()["paths"])

        monitor = client.get("/distance/stream", headers={"Accept": "text/html"})
        assert monitor.status_code == 200
        assert monitor.headers["content-type"] == "text/html; charset=utf-8"
        assert monitor.headers["vary"] == "Accept"
        assert "초음파 실시간 거리" in monitor.text
        assert "new EventSource('/distance/stream')" in monitor.text
        assert "events.prepend(item)" in monitor.text

        result = client.get("/video")
        assert result.headers["content-type"] == "multipart/x-mixed-replace; boundary=frame"
        assert result.content.endswith(b"synthetic-jpeg\r\n")
        assert client.get("/distance").status_code == 503
        readings.record(0.15)
        result = client.get("/distance")
        assert result.json()["distanceM"] == 0.15
        trigger_id = result.json()["recognitionTriggerId"]
        assert isinstance(trigger_id, str)
        assert result.json()["recognitionPhase"] == "COLLECTING"
        assert result.headers["cache-control"] == "no-store"
        assert client.get(f"/recognition/{trigger_id}/final-frame").status_code == 404

        readings.record(0.09)
        final_sample = client.get("/distance").json()
        assert final_sample["recognitionTriggerId"] == trigger_id
        assert final_sample["recognitionPhase"] == "FINAL"
        assert final_sample["recognitionFinalAt"] == final_sample["measuredAt"]
        final_response = client.get(f"/recognition/{trigger_id}/final-frame")
        assert final_response.status_code == 200
        assert final_response.headers["content-type"] == "image/jpeg"
        assert final_response.headers["cache-control"] == "no-store"
        assert final_response.content == b"synthetic-jpeg"
        assert not sensor_closed

    assert sensor_closed
    webcam.VideoCapture.assert_called_once_with("/dev/video2", webcam.CAP_V4L2)
    camera = webcam.VideoCapture.return_value
    camera.set.assert_any_call(webcam.CAP_PROP_FRAME_WIDTH, WIDTH)
    camera.set.assert_any_call(webcam.CAP_PROP_FRAME_HEIGHT, HEIGHT)
    camera.set.assert_any_call(webcam.CAP_PROP_FPS, TARGET_FPS)
    camera.set.assert_any_call(webcam.CAP_PROP_AUTOFOCUS, 0)
    camera.set.assert_any_call(webcam.CAP_PROP_FOCUS, 40)
    camera.release.assert_called_once()


def test_camera_is_released_when_sensor_startup_fails(webcam: MagicMock) -> None:
    with (
        patch("app.main.ultrasonic_readings", side_effect=RuntimeError("sensor unavailable")),
        pytest.raises(RuntimeError, match="sensor unavailable"),
        TestClient(app),
    ):
        pass

    webcam.VideoCapture.return_value.release.assert_called_once()


def test_webcam_open_failure_releases_device(webcam: MagicMock) -> None:
    camera = webcam.VideoCapture.return_value
    camera.isOpened.return_value = False
    with pytest.raises(RuntimeError, match="USB 웹캠을 열 수 없습니다"), camera_frames():
        pass
    camera.release.assert_called_once()
    camera.read.assert_not_called()


def test_webcam_without_autofocus_still_streams(webcam: MagicMock, caplog: pytest.LogCaptureFixture) -> None:
    caplog.set_level("INFO")
    camera = webcam.VideoCapture.return_value
    camera.get.side_effect = None
    camera.get.return_value = 0.0
    with camera_frames() as frames:
        assert next(frames.frames()).endswith(b"synthetic-jpeg\r\n")
    assert "자동 초점 비활성화" in caplog.text
    camera.release.assert_called_once()


@pytest.mark.parametrize("raw_jpeg", [b"\xff\xd8\xff\xc4synthetic\xff\xd9", b"\xff\xd8synthetic\xff\xd9"])
def test_webcam_mjpeg_passthrough_and_fallback(webcam: MagicMock, raw_jpeg: bytes) -> None:
    camera = webcam.VideoCapture.return_value
    mjpg = int.from_bytes(b"MJPG", "little")
    webcam.VideoWriter_fourcc.return_value = mjpg
    camera.get.side_effect = lambda prop: mjpg if prop == webcam.CAP_PROP_FOURCC else 1.0
    raw_frame = SimpleNamespace(tobytes=lambda: raw_jpeg)

    def read():
        sleep(0.05)
        return True, raw_frame

    camera.read.side_effect = read
    with camera_frames() as frames:
        part = next(frames.frames())
        camera.set.assert_any_call(webcam.CAP_PROP_AUTOFOCUS, 0)
        camera.set.assert_any_call(webcam.CAP_PROP_CONVERT_RGB, 0)
        if b"\xff\xc4" in raw_jpeg:
            assert part.endswith(raw_jpeg + b"\r\n")
            webcam.imencode.assert_not_called()
        else:
            assert part.endswith(b"synthetic-jpeg\r\n")
            camera.set.assert_any_call(webcam.CAP_PROP_CONVERT_RGB, 1)
            webcam.imencode.assert_called()
    camera.release.assert_called_once()


def test_webcam_read_failure_releases_device(webcam: MagicMock) -> None:
    camera = webcam.VideoCapture.return_value
    camera.read.side_effect = [(True, object()), (False, None)]
    with camera_frames() as frames:
        with frames.condition:
            assert frames.condition.wait_for(lambda: frames.stopped, timeout=1)
        assert list(frames.frames()) == []
    camera.release.assert_called_once()
