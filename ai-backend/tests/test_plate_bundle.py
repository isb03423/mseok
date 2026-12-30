from hashlib import sha256
from pathlib import Path
from threading import Lock
from typing import Any

import pytest

from providers import plate_ocr
from providers.plate_model import model_config


def candidate(text: str, detection: float, ocr: float, valid: bool) -> dict[str, Any]:
    return {
        "text": text,
        "box": [4, 8, 100, 50],
        "yolo_confidence": detection,
        "ocr_confidence": ocr,
        "format_valid": valid,
    }


def test_bundle_adapts_multiple_candidates_to_existing_api() -> None:
    detections = [candidate("00", 0.98, 0.99, False), candidate("00가0000", 0.92, 0.85, True)]
    response = plate_ocr.bundle_response({"detections": detections, "processing_ms": 75.0}, 0.5, 0.8)
    assert response["status"] == "SUCCESS"
    assert response["plateNumber"] == "00가0000"
    assert "confidence" not in response
    assert response["boundingBox"] == [4, 8, 100, 50]
    assert response["candidates"][0]["formatValid"] is False
    assert response["detectionConfidence"] == 0.92
    assert response["ocrConfidence"] == 0.85
    assert response["modelVersion"] == plate_ocr.BUNDLE_VERSION


@pytest.mark.parametrize(
    ("detections", "expected_status", "expected_number"),
    [
        ([], "FAIL", None),
        ([candidate("000", 0.91, 0.9, False)], "LOW_CONFIDENCE", None),
        ([candidate("가나다라00가0000", 0.91, 0.9, True)], "LOW_CONFIDENCE", None),
        ([candidate("00가0000", 0.65, 0.98, True)], "SUCCESS", "00가0000"),
        ([candidate("00가0000", 0.5, 0.8, True)], "SUCCESS", "00가0000"),
        ([candidate("00가0000", 0.49, 0.98, True)], "LOW_CONFIDENCE", "00가0000"),
        ([candidate("00가0000", 0.95, 0.79, True)], "LOW_CONFIDENCE", "00가0000"),
    ],
)
def test_bundle_failure_states(
    detections: list[dict[str, Any]],
    expected_status: str,
    expected_number: str | None,
) -> None:
    response = plate_ocr.bundle_response({"detections": detections, "processing_ms": 2.0}, 0.5, 0.8)
    assert (response["status"], response["plateNumber"]) == (expected_status, expected_number)
    selected = detections[0] if detections else None
    assert response["detectionConfidence"] == (selected["yolo_confidence"] if selected else None)
    assert response["ocrConfidence"] == (selected["ocr_confidence"] if selected else None)


def test_verify_bundle_rejects_missing_or_modified_weights(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(model_config, "BUNDLE_DIRECTORY", tmp_path)
    for role in ("DETECTION", "ROW", "CHARACTER", "OCR"):
        monkeypatch.delenv(f"PLATE_{role}_MODEL_PATH", raising=False)
        monkeypatch.delenv(f"PLATE_{role}_MODEL_SHA256", raising=False)
    model = tmp_path / "assets/plate_yolo11s.pt"
    model.parent.mkdir()
    (tmp_path / "SHA256.txt").write_text(f"{sha256(b'weight').hexdigest().upper()}  assets/plate_yolo11s.pt\n")
    with pytest.raises(FileNotFoundError):
        plate_ocr.verify_bundle(True)
    model.write_bytes(b"changed")
    with pytest.raises(RuntimeError):
        plate_ocr.verify_bundle(True)
    model.write_bytes(b"weight")
    assert plate_ocr.verify_bundle(True) == model
    with pytest.raises(FileNotFoundError):
        plate_ocr.verify_bundle(False)


def test_verify_bundle_uses_configured_paths_and_checksums(tmp_path: Path, monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setattr(model_config, "AI_BACKEND_DIRECTORY", tmp_path)
    weights = tmp_path / "custom weights"
    weights.mkdir()
    for role in ("DETECTION", "ROW", "CHARACTER", "OCR"):
        path = weights / f"{role.lower()}.pt"
        content = role.encode()
        path.write_bytes(content)
        configured_path = path if role == "OCR" else path.relative_to(tmp_path)
        monkeypatch.setenv(f"PLATE_{role}_MODEL_PATH", str(configured_path))
        monkeypatch.setenv(f"PLATE_{role}_MODEL_SHA256", sha256(content).hexdigest())

    models = model_config.ModelPaths.from_environment()
    assert models.detection == weights / "detection.pt"
    assert models.row == weights / "row.pt"
    assert models.character == weights / "character.pt"
    assert models.ocr == weights / "ocr.pt"
    assert plate_ocr.verify_bundle(False, models) == models.detection

    models.row.write_bytes(b"modified")
    with pytest.raises(RuntimeError, match="row.pt"):
        plate_ocr.verify_bundle(False, models)


def test_annotation_draws_boxes_on_the_matching_frame(monkeypatch: pytest.MonkeyPatch) -> None:
    cv2 = pytest.importorskip("cv2")
    np = pytest.importorskip("numpy")
    inference = plate_ocr.PlateInference.__new__(plate_ocr.PlateInference)
    inference.lock = Lock()
    _, jpeg = cv2.imencode(".jpg", np.zeros((120, 160, 3), dtype=np.uint8))
    raw = jpeg.tobytes()
    monkeypatch.setattr(inference, "_detect", lambda _: [([20, 40, 100, 75], 0.9)])
    annotated = inference.annotate(raw)
    assert annotated is not None
    pixels = cv2.imdecode(np.frombuffer(annotated, dtype=np.uint8), cv2.IMREAD_COLOR)
    blue, green, red = pixels[40, 45]
    assert red < 30 and green > 230 and blue < 30
    monkeypatch.setattr(inference, "_detect", lambda _: [])
    unmarked = inference.annotate(raw)
    assert unmarked is not None
    pixels = cv2.imdecode(np.frombuffer(unmarked, dtype=np.uint8), cv2.IMREAD_COLOR)
    assert not pixels.any()
    with inference.lock:
        assert inference.annotate(raw) is None
