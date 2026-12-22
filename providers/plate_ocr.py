"""CPU plate inference shared by the camera worker and FastAPI image APIs."""

import json
import os
import re
from base64 import b64decode
from email import policy
from email.parser import BytesParser
from hashlib import file_digest
from io import BytesIO
from pathlib import Path
from threading import Lock
from typing import Any

MAX_PIXELS = 16_000_000
BUNDLE_DIRECTORY = Path(__file__).resolve().parent / "plate_model"
BUNDLE_VERSION = "yolo11s-row100-character11s-crnn84"
SERVICE_PLATE = re.compile(r"(?:[가-힣]{2})?[0-9]{2,3}[가-힣][0-9]{4}")


def verify_bundle(detector_only: bool) -> Path:
    manifest = BUNDLE_DIRECTORY / "SHA256.txt"
    expected = dict(line.split(maxsplit=1)[::-1] for line in manifest.read_text().splitlines() if line.strip())
    files = (
        ("plate_yolo11s.pt",)
        if detector_only
        else ("plate_yolo11s.pt", "row_detector_100ep.pt", "character_yolo11s.pt", "crnn_ctc_best84.pt")
    )
    for filename in files:
        relative = f"assets/{filename}"
        path = BUNDLE_DIRECTORY / relative
        with path.open("rb") as weight:
            if file_digest(weight, "sha256").hexdigest().upper() != expected.get(relative):
                raise RuntimeError(f"모델 가중치 체크섬 불일치: {filename}")
    return BUNDLE_DIRECTORY / "assets/plate_yolo11s.pt"


def bundle_response(result: dict[str, Any], detection_threshold: float, ocr_threshold: float) -> dict[str, Any]:
    candidates = [
        {
            "plateNumber": item["text"],
            "boundingBox": item["box"],
            "detectionConfidence": item["yolo_confidence"],
            "ocrConfidence": item["ocr_confidence"],
            "formatValid": item["format_valid"],
        }
        for item in result["detections"]
    ]
    # Spring의 PlateNumberNormalizer가 허용하는 형식만 이벤트의 차량번호로 반환합니다.
    valid = next(
        (
            candidate
            for candidate in candidates
            if candidate["formatValid"] and SERVICE_PLATE.fullmatch(candidate["plateNumber"])
        ),
        None,
    )
    selected = valid or (candidates[0] if candidates else None)
    return {
        "status": (
            "SUCCESS"
            if valid is not None
            and valid["detectionConfidence"] >= detection_threshold
            and valid["ocrConfidence"] >= ocr_threshold
            else "LOW_CONFIDENCE"
            if candidates
            else "FAIL"
        ),
        "plateNumber": valid["plateNumber"] if valid else None,
        "boundingBox": selected["boundingBox"] if selected else None,
        "detectionConfidence": selected["detectionConfidence"] if selected else None,
        "ocrConfidence": selected["ocrConfidence"] if selected else None,
        "candidates": candidates,
        "processingMs": result["processing_ms"],
        "modelVersion": BUNDLE_VERSION,
    }


def read_image(content_type: str, body: bytes) -> bytes:
    media_type = content_type.partition(";")[0].strip().lower()
    if media_type == "application/json":
        payload = json.loads(body)
        if not isinstance(payload, dict) or not isinstance(payload.get("image"), str):
            raise ValueError("image must contain a Base64 string")
        return b64decode(payload["image"], validate=True)
    if media_type == "multipart/form-data" and "\r" not in content_type and "\n" not in content_type:
        header = f"Content-Type: {content_type}\r\nMIME-Version: 1.0\r\n\r\n"
        message = BytesParser(policy=policy.default).parsebytes(header.encode("ascii") + body)
        for part in message.iter_parts():
            if part.get_param("name", header="Content-Disposition") == "image":
                image = part.get_payload(decode=True)
                if isinstance(image, bytes) and image:
                    return image
    raise ValueError("image part is missing")


class InvalidImage(ValueError):
    pass


class InferenceBusy(RuntimeError):
    pass


class PlateInference:
    def __init__(
        self, cpu_threads: int, detection_threshold: float, detection_success_threshold: float, ocr_threshold: float
    ) -> None:
        # Load and warm up the same models once in the FastAPI lifespan.
        os.environ["YOLO_AUTOINSTALL"] = "False"
        os.environ["YOLO_OFFLINE"] = "True"
        import numpy as np
        import torch
        from PIL import Image

        from .plate_model.plate_backend import PlateRecognizer

        if (
            cpu_threads < 1
            or not 0 < detection_threshold <= 1
            or not 0 < detection_success_threshold <= 1
            or not 0 < ocr_threshold <= 1
        ):
            raise ValueError("Invalid plate model configuration")
        Image.MAX_IMAGE_PIXELS = MAX_PIXELS
        torch.set_num_threads(cpu_threads)
        verify_bundle(False)
        self.detection_threshold = detection_threshold
        self.detection_success_threshold = detection_success_threshold
        self.ocr_threshold = ocr_threshold
        self.recognizer = PlateRecognizer(device="cpu", confidence=detection_threshold)
        self.lock = Lock()
        self.model = self.recognizer.engine.yolo
        self._detect(np.zeros((480, 640, 3), dtype=np.uint8))
        crop = np.zeros((100, 300, 3), dtype=np.uint8)
        self.recognizer.engine.row_locator.locate(crop)
        self.recognizer.engine.character_locator.locate(crop)

    @staticmethod
    def decode_image(raw: bytes) -> Any:
        import numpy as np
        from PIL import Image, ImageOps

        try:
            with Image.open(BytesIO(raw)) as photo:
                if photo.width * photo.height > MAX_PIXELS:
                    raise InvalidImage("image dimensions are too large")
                return np.asarray(ImageOps.exif_transpose(photo).convert("RGB"))[:, :, ::-1].copy()
        except (ValueError, OSError, Image.DecompressionBombError) as error:
            raise InvalidImage("Unsupported or damaged image") from error

    def _detect(self, pixels: Any) -> list[tuple[list[float], float]]:
        import cv2

        try:
            detection = self.model.predict(
                pixels, device="cpu", conf=self.detection_threshold, save=False, verbose=False
            )[0]
        except cv2.error as error:
            raise RuntimeError("YOLO image processing failed") from error
        boxes = detection.boxes
        if boxes is None or not len(boxes):
            return []
        return sorted(
            zip(boxes.xyxy.tolist(), boxes.conf.tolist(), strict=True), key=lambda candidate: candidate[1], reverse=True
        )[:5]

    def detect(self, raw: bytes) -> dict[str, Any]:
        pixels = self.decode_image(raw)
        if not self.lock.acquire(timeout=5):
            raise InferenceBusy()
        try:
            ranked = self._detect(pixels)
        finally:
            self.lock.release()
        height, width = pixels.shape[:2]
        return {"width": width, "height": height, "boxes": [box for box, _ in ranked]}

    def annotate(self, raw: bytes) -> bytes | None:
        # Live video skips frames while OCR owns the shared YOLO model.
        if not self.lock.acquire(blocking=False):
            return None
        try:
            pixels = self.decode_image(raw)
            ranked = self._detect(pixels)
        finally:
            self.lock.release()
        import cv2

        try:
            height, width = pixels.shape[:2]
            for box, score in ranked:
                x1, y1, x2, y2 = (round(value) for value in box)
                x1, y1 = max(0, x1), max(0, y1)
                x2, y2 = min(width - 1, x2), min(height - 1, y2)
                if x2 <= x1 or y2 <= y1:
                    continue
                cv2.rectangle(pixels, (x1, y1), (x2, y2), (0, 255, 0), 2)
                cv2.putText(
                    pixels, f"plate {score:.2f}", (x1, max(15, y1 - 6)), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 255, 0), 1
                )
            ok, jpeg = cv2.imencode(".jpg", pixels)
            if not ok:
                raise RuntimeError("JPEG encoding failed")
        except cv2.error as error:
            raise RuntimeError("JPEG rendering failed") from error
        return jpeg.tobytes()

    def recognize(self, raw: bytes) -> dict[str, Any]:
        import cv2

        pixels = self.decode_image(raw)
        if not self.lock.acquire(timeout=5):
            raise InferenceBusy()
        try:
            return bundle_response(
                self.recognizer.recognize(pixels), self.detection_success_threshold, self.ocr_threshold
            )
        except cv2.error as error:
            raise RuntimeError("OCR image processing failed") from error
        finally:
            self.lock.release()


def load_plate_inference() -> PlateInference | None:
    camera_configured = bool(os.getenv("CAMERA_SOURCE_URL") or os.getenv("CAMERA_RELAY_SOURCE_URL"))
    if os.getenv("PLATE_MODELS_ENABLED", "1" if camera_configured else "0") != "1":
        return None
    return PlateInference(
        int(os.getenv("PLATE_CPU_THREADS", "4")),
        float(os.getenv("PLATE_DETECTION_THRESHOLD", "0.20")),
        float(os.getenv("PLATE_DETECTION_SUCCESS_THRESHOLD", "0.5")),
        float(os.getenv("PLATE_OCR_THRESHOLD", os.getenv("PLATE_RECOGNITION_THRESHOLD", "0.8"))),
    )
