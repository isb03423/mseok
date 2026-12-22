from fastapi.testclient import TestClient
from pytest import MonkeyPatch

from app import main
from app.main import app


def test_health() -> None:
    with TestClient(app) as client:
        response = client.get("/health")

    assert response.status_code == 200
    assert response.json() == {"status": "ok"}


def test_model_health_distinguishes_unconfigured_and_ready(monkeypatch: MonkeyPatch) -> None:
    monkeypatch.setattr(main, "load_plate_inference", lambda: None)
    with TestClient(app) as client:
        assert client.get("/health/models").json() == {
            "recognition": {"status": "notConfigured"},
            "detection": {"status": "notConfigured"},
        }
    monkeypatch.setattr(main, "load_plate_inference", object)
    with TestClient(app) as client:
        result = client.get("/health/models").json()
    assert result["recognition"] == {"status": "ready", "modelVersion": main.BUNDLE_VERSION}
    assert result["detection"] == result["recognition"]
