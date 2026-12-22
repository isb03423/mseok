from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Event, Thread
from time import monotonic, sleep, time
from urllib.parse import urlsplit

from fastapi.testclient import TestClient
from pytest import MonkeyPatch

from app import camera_stream, main
from app.main import app

HEADERS = {"X-Service-Key": "local-test-only"}
SESSION = {"viewerId": 10, "protocol": "MJPEG"}


def test_camera_checks_access_and_serves_annotated_jpeg(monkeypatch: MonkeyPatch) -> None:
    frame = b"--camera\r\nContent-Type: image/jpeg\r\n\r\n\xff\xd8\xff\xd9\r\n--camera--\r\n"
    online = Event()
    annotated = b"\xff\xd8annotated\xff\xd9"

    class Inference:
        def annotate(self, jpeg: bytes) -> bytes:
            assert jpeg == b"\xff\xd8\xff\xd9"
            return annotated

    monkeypatch.setattr(main, "load_plate_inference", Inference)
    monkeypatch.setattr(camera_stream, "PLAYBACK_IDLE_SECONDS", 0.1)

    class Camera(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            if not online.is_set():
                self.send_response(503)
                self.end_headers()
                return
            self.send_response(200)
            self.send_header("Content-Type", "multipart/x-mixed-replace; boundary=camera")
            self.send_header("Content-Length", str(len(frame)))
            self.end_headers()
            self.wfile.write(frame)

    with ThreadingHTTPServer(("127.0.0.1", 0), Camera) as server:
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
            monkeypatch.setenv("CAMERA_SOURCE_URL", f"http://127.0.0.1:{server.server_port}/video")
            monkeypatch.setenv("CAMERA_FACILITY_ID", "3")
            monkeypatch.setenv("CAMERA_ID", "7")
            monkeypatch.setenv("CAMERA_PLAYBACK_BASE_URL", "https://camera.example.test")
            monkeypatch.delenv("CAMERA_RELAY_BASE_URL", raising=False)
            with TestClient(app) as client:
                session_path = "/internal/cameras/7/live-sessions"
                assert client.post(session_path, json=SESSION).status_code == 401
                assert client.post(session_path, headers=HEADERS, json=SESSION).status_code == 503
                assert client.get("/internal/cameras/7/status", headers=HEADERS).json()["data"]["status"] == "OFFLINE"
                assert client.get("/internal/cameras?facilityId=4", headers=HEADERS).json()["data"]["cameras"] == []
                assert (
                    client.post("/internal/cameras/8/live-sessions", headers=HEADERS, json=SESSION).status_code == 404
                )
                assert (
                    client.post(session_path, headers=HEADERS, json={**SESSION, "protocol": "WEBRTC"}).status_code
                    == 400
                )

                online.set()
                deadline = monotonic() + 3
                while app.state.live_plate_detection.processed is None and monotonic() < deadline:
                    sleep(0.01)
                assert app.state.live_plate_detection.processed is not None
                cameras = client.get("/internal/cameras?facilityId=3", headers=HEADERS).json()["data"]["cameras"]
                assert [(camera["cameraId"], camera["status"], camera["streamType"]) for camera in cameras] == [
                    (7, "ONLINE", "MJPEG")
                ]
                session = client.post(session_path, headers=HEADERS, json=SESSION)
                assert session.status_code == 201
                url = urlsplit(session.json()["data"]["playbackUrl"])
                assert url.hostname == "camera.example.test"
                path = url.path
                assert path.endswith("/live.mjpg")
                assert client.get(path.replace("/camera-playback/", "/camera-playback/0")).status_code == 404
                assert client.get(path.replace("live.mjpg", "unknown")).status_code == 404
                result = client.get(path)
                assert result.headers["content-type"] == "multipart/x-mixed-replace; boundary=frame"
                assert annotated in result.content
                assert b"\xff\xd8\xff\xd9" not in result.content
                assert session.json()["data"]["annotated"] is True
                status_path = urlsplit(session.json()["data"]["overlayUrl"]).path
                assert status_path.endswith("/detections.sse")
                expires = int(path.split("/")[2].split(".")[0])
                clock = iter([expires - 1, expires - 1, expires, expires])
                monkeypatch.setattr(camera_stream, "time", lambda: next(clock, expires))
                status = client.get(status_path)
                assert status.headers["content-type"].startswith("text/event-stream")
                assert '"ultrasonic":' in status.text
                assert '"videoStalled":' in status.text
                assert "event: expired" in status.text
                assert client.get(status_path).status_code == 404
                after_expiry = time() + camera_stream.SESSION_SECONDS + 1
                monkeypatch.setattr(camera_stream, "time", lambda: after_expiry)
                assert client.get(path).status_code == 404
        finally:
            server.shutdown()
            worker.join(timeout=2)
