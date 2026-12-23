"""번호판 추론에 사용할 가중치 경로와 무결성 설정."""

import os
from dataclasses import dataclass
from hashlib import file_digest
from pathlib import Path

BUNDLE_DIRECTORY = Path(__file__).resolve().parent
AI_BACKEND_DIRECTORY = BUNDLE_DIRECTORY.parent.parent


def _model_path(env_name: str, default_filename: str) -> Path:
    configured = os.getenv(env_name)
    if configured is None:
        return BUNDLE_DIRECTORY / "assets" / default_filename
    if not configured.strip():
        raise ValueError(f"모델 경로가 비어 있습니다: {env_name}")
    return (AI_BACKEND_DIRECTORY / Path(configured).expanduser()).resolve()


@dataclass(frozen=True)
class ModelPaths:
    detection: Path
    row: Path
    character: Path
    ocr: Path

    @classmethod
    def from_environment(cls) -> "ModelPaths":
        return cls(
            detection=_model_path("PLATE_DETECTION_MODEL_PATH", "plate_yolo11s.pt"),
            row=_model_path("PLATE_ROW_MODEL_PATH", "row_detector_100ep.pt"),
            character=_model_path("PLATE_CHARACTER_MODEL_PATH", "character_yolo11s.pt"),
            ocr=_model_path("PLATE_OCR_MODEL_PATH", "crnn_ctc_best84.pt"),
        )


def verify_bundle(detector_only: bool, models: ModelPaths | None = None) -> Path:
    models = models or ModelPaths.from_environment()
    files = [(models.detection, os.getenv("PLATE_DETECTION_MODEL_SHA256"))]
    if not detector_only:
        files.extend(
            [
                (models.row, os.getenv("PLATE_ROW_MODEL_SHA256")),
                (models.character, os.getenv("PLATE_CHARACTER_MODEL_SHA256")),
                (models.ocr, os.getenv("PLATE_OCR_MODEL_SHA256")),
            ]
        )

    expected = {}
    if any(checksum is None for _, checksum in files):
        manifest = BUNDLE_DIRECTORY / "SHA256.txt"
        for line in manifest.read_text(encoding="utf-8").splitlines():
            if line.strip():
                checksum, filename = line.split(maxsplit=1)
                expected[(BUNDLE_DIRECTORY / filename).resolve()] = checksum

    for path, checksum in files:
        expected_hash = checksum if checksum is not None else expected.get(path.resolve(), "")
        with path.open("rb") as weight:
            if file_digest(weight, "sha256").hexdigest().upper() != expected_hash.upper():
                raise RuntimeError(f"모델 가중치 체크섬 불일치: {path.name}")
    return models.detection
