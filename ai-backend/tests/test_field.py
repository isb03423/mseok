from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

import pytest
from fastapi import HTTPException
from fastapi.testclient import TestClient
from pytest import MonkeyPatch

from app import field, main
from app.main import app

client = TestClient(app)
HEADERS = {"X-Service-Key": "local-test-only"}


def test_service_key_required(monkeypatch: MonkeyPatch) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    response = client.get("/internal/cameras?facilityId=3")
    assert response.status_code == 401
    assert response.headers["content-type"] == "application/problem+json"


def test_missing_provider_returns_service_unavailable(monkeypatch: MonkeyPatch) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    monkeypatch.delenv("EQUIPMENT_PREDICTION_BASE_URL", raising=False)
    response = client.get("/internal/cameras?facilityId=3", headers=HEADERS)
    assert response.status_code == 503
    assert response.json()["code"] == "FIELD_SERVICE_UNAVAILABLE"


def test_image_routes_use_local_inference_and_equipment_uses_provider(monkeypatch: MonkeyPatch) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    calls = []

    class Inference:
        def detect(self, raw: bytes) -> dict:
            calls.append(("detect", raw))
            return {"boxes": []}

        def recognize(self, raw: bytes) -> dict:
            calls.append(("recognize", raw))
            return {"status": "FAIL"}

    def provider(name: str, path: str, *_args) -> dict:
        calls.append((name, path))
        return {"code": "SUCCESS", "data": {}}

    monkeypatch.setattr(main, "load_plate_inference", Inference)
    monkeypatch.setattr(field, "provider_call", provider)
    with TestClient(app) as local_client:
        assert local_client.post(
            "/internal/plate-recognitions", headers=HEADERS, files={"image": ("synthetic.jpg", b"test", "image/jpeg")}
        ).json()["data"] == {"status": "FAIL"}
        assert local_client.post("/internal/plate-detections", headers=HEADERS, json={"image": "dGVzdA=="}).json()[
            "data"
        ] == {"boxes": []}
        assert local_client.post("/internal/plate-detections", headers=HEADERS, json={"image": "!"}).status_code == 400
        assert (
            local_client.post(
                "/internal/equipments/4/predictions",
                headers=HEADERS,
                json={"telemetryWindow": [{"temperatureC": 20}], "operatingHours": 10},
            ).status_code
            == 200
        )
    assert calls == [
        ("recognize", b"test"),
        ("detect", b"test"),
        ("EQUIPMENT_PREDICTION", "/internal/equipments/4/predictions"),
    ]


def test_invalid_recognition_request_is_rejected(monkeypatch: MonkeyPatch) -> None:
    monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
    assert client.post("/internal/plate-recognitions", headers=HEADERS, content=b"x").status_code == 415
    monkeypatch.setattr(field, "MAX_IMAGE_REQUEST_BYTES", 3)
    assert client.post("/internal/plate-recognitions", headers=HEADERS, json={"image": "aaaa"}).status_code == 413


def test_provider_http_boundary_and_no_credential_redirect(monkeypatch: MonkeyPatch) -> None:
    requests: list[tuple[str, str | None]] = []

    class Provider(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            requests.append((self.path, self.headers.get("X-Service-Key")))
            if self.path.endswith("facilityId=9"):
                self.send_response(302)
                self.send_header("Location", "/unexpected")
                self.end_headers()
                return
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.end_headers()
            self.wfile.write(b'{"cameras":[{"cameraId":3,"status":"ONLINE"}]}')

    with ThreadingHTTPServer(("127.0.0.1", 0), Provider) as server:
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            monkeypatch.setenv("FIELD_SERVICE_KEY", "local-test-only")
            monkeypatch.setenv("EQUIPMENT_PREDICTION_BASE_URL", f"http://127.0.0.1:{server.server_port}")
            monkeypatch.setenv("EQUIPMENT_PREDICTION_SERVICE_KEY", "local-relay-test-only")
            response = field.provider_call("EQUIPMENT_PREDICTION", "/internal/cameras?facilityId=1")
            assert response["data"]["cameras"][0]["cameraId"] == 3
            with pytest.raises(HTTPException) as error:
                field.provider_call("EQUIPMENT_PREDICTION", "/internal/cameras?facilityId=9")
            assert error.value.status_code == 502
            assert requests == [
                ("/internal/cameras?facilityId=1", "local-relay-test-only"),
                ("/internal/cameras?facilityId=9", "local-relay-test-only"),
            ]
        finally:
            server.shutdown()
            worker.join(timeout=2)
