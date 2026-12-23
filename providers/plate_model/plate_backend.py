"""Backend inference derived from the tested viewer; BGR images, xyxy boxes."""

from __future__ import annotations

import os
import re
import threading
import time
from pathlib import Path

import cv2
import numpy as np
import torch
from ultralytics import YOLO

from .model_config import ModelPaths
from .ocr_engine import _short_error, load_ocr_model

PLATE_RE = re.compile(r"^(?:[가-힣]{2,4})?[0-9]{2,3}[가-힣][0-9]{4}$")


def _resolve_device(requested: str) -> torch.device:
    requested = requested.lower()
    if requested == "auto":
        return torch.device("cuda:0" if torch.cuda.is_available() else "cpu")
    if requested.startswith("cuda") and not torch.cuda.is_available():
        raise RuntimeError("CUDA를 요청했지만 사용할 수 없습니다. --device cpu를 사용하세요.")
    return torch.device(requested)


class InferenceEngine:
    def __init__(
        self,
        yolo_path: Path,
        ocr_path: Path,
        device="auto",
        yolo_confidence=0.35,
        ocr_engine: str = "crnn",
        ocr_config: dict | None = None,
        prefer_file_config: bool = True,
        use_character_boxes: bool = True,
        row_path: Path | None = None,
        character_path: Path | None = None,
    ):
        self.yolo_path = Path(yolo_path).expanduser().resolve()
        self.ocr_path = Path(ocr_path).expanduser().resolve()
        if not self.yolo_path.is_file():
            raise FileNotFoundError(f"YOLO 모델 파일이 없습니다: {self.yolo_path}")
        if not self.ocr_path.is_file():
            raise FileNotFoundError(f"OCR 모델 파일이 없습니다: {self.ocr_path}")
        self.device = _resolve_device(device)
        self.yolo_confidence = float(yolo_confidence)
        try:
            self.yolo = YOLO(str(self.yolo_path))
        except Exception as exc:
            raise RuntimeError(
                f"YOLO 모델을 불러오지 못했습니다: {self.yolo_path.name}\n"
                "ultralytics로 학습한 YOLO .pt 파일인지(OCR 파일을 고르지 않았는지) 확인하세요.\n\n"
                f"(세부 오류) {_short_error(exc)}"
            ) from exc
        if self.yolo.task not in ("detect", "segment", "pose"):
            raise RuntimeError(f"번호판 위치를 찾는 탐지(detect) 모델이 아닙니다. (모델 종류: {self.yolo.task})")
        self.ocr = load_ocr_model(self.ocr_path, ocr_engine, ocr_config, prefer_file_config, self.device)
        self.ocr_kind = self.ocr.config["engine"]
        self.ocr_description = self.ocr.description
        self.character_locator = None
        self.row_locator = None
        from .plate_crnn import COLOR_ROW_PREPROCESS, ROW_PREPROCESS

        if use_character_boxes and self.ocr.config["resize"] in (ROW_PREPROCESS, COLOR_ROW_PREPROCESS):
            from .character_rows import CharacterLocator
            from .row_regions import RowLocator

            if character_path is None or row_path is None:
                models = ModelPaths.from_environment()
                character_path = character_path or models.character
                row_path = row_path or models.row

            if not character_path.is_file():
                raise FileNotFoundError(f"글자 검출 가중치가 없습니다. {character_path}")
            self.character_locator = CharacterLocator(str(self.device), character_path)
            if row_path.is_file():
                self.row_locator = RowLocator(str(self.device), row_path)
                self.ocr_description += " · 100에폭 줄 검출"
            else:
                self.ocr_description += " · 글자 박스 기반 줄 자르기"

    @property
    def device_label(self) -> str:
        if self.device.type == "cuda":
            return f"CUDA ({torch.cuda.get_device_name(self.device)})"
        return "CPU"

    def _ocr_infer(self, crop_bgr: np.ndarray) -> tuple[str, float]:
        rows = self.row_locator.locate(crop_bgr) if self.row_locator else []
        used_characters = not rows
        if used_characters:
            rows = self.character_locator.locate(crop_bgr) if self.character_locator else []
        if rows:
            results = [self.ocr.recognize_line(row) for row in rows]
            text = "".join(line for line, _ in results)
            confidence = min(score for _, score in results)
            if self.row_locator and not used_characters:
                from .crop_refinement import refine

                text, confidence = refine(crop_bgr, self.row_locator, rows, results, self.ocr.recognize_line)
            if used_characters and len(rows) == 1 and re.fullmatch(r"[0-9]{2,3}[가-힣][0-9]{3}", text):
                expanded = self.character_locator.locate(crop_bgr, recover_edge=True)
                if len(expanded) == 1 and expanded[0].shape != rows[0].shape:
                    retry, retry_score = self.ocr.recognize_line(expanded[0])
                    if PLATE_RE.fullmatch(retry):
                        text, confidence = retry, retry_score
        else:
            text, confidence = self.ocr.recognize(crop_bgr)
        # 번호판에는 공백이 없으므로 PaddleOCR 등이 넣은 공백은 지운다.
        return "".join(text.split()), confidence

    def infer(self, image_bgr: np.ndarray) -> tuple[list[dict], float]:
        started = time.perf_counter()
        yolo_device = 0 if self.device.type == "cuda" else "cpu"
        results = self.yolo.predict(source=image_bgr, conf=self.yolo_confidence, device=yolo_device, verbose=False)
        height, width = image_bgr.shape[:2]
        detections = []
        boxes = results[0].boxes if results else None
        if boxes is not None:
            kept_boxes = []
            for box in sorted(boxes, key=lambda b: float(b.conf[0]), reverse=True):
                coords = box.xyxy[0].detach().cpu().tolist()
                area = max(0, coords[2] - coords[0]) * max(0, coords[3] - coords[1])
                duplicate = False
                for previous in kept_boxes:
                    prev = previous.xyxy[0].detach().cpu().tolist()
                    intersection = max(0, min(coords[2], prev[2]) - max(coords[0], prev[0])) * max(
                        0, min(coords[3], prev[3]) - max(coords[1], prev[1])
                    )
                    prev_area = max(0, prev[2] - prev[0]) * max(0, prev[3] - prev[1])
                    union = area + prev_area - intersection
                    if union > 0 and (
                        intersection / union >= 0.5
                        or (min(area, prev_area) > 0 and intersection / min(area, prev_area) >= 0.85)
                    ):
                        duplicate = True
                        break
                if not duplicate:
                    kept_boxes.append(box)
            for box in kept_boxes:
                x1, y1, x2, y2 = (round(value) for value in box.xyxy[0].detach().cpu().tolist())
                x1, y1 = max(0, x1), max(0, y1)
                x2, y2 = min(width, x2), min(height, y2)
                if x2 <= x1 or y2 <= y1:
                    continue
                padding = 6
                # Use the standard crop for a detected single text line; expand other layouts.
                crop = image_bgr[
                    max(0, y1 - padding) : min(height, y2 + padding), max(0, x1 - padding) : min(width, x2 + padding)
                ]
                if crop.size == 0:
                    continue
                if self.row_locator:
                    from .row_regions import row_crops

                    _, detected_layout = row_crops(self.row_locator.model, crop, self.row_locator.device)
                    if detected_layout != "line":
                        top_padding = max(padding, round((y2 - y1) * 0.28))
                        crop = image_bgr[
                            max(0, y1 - top_padding) : min(height, y2 + padding),
                            max(0, x1 - padding) : min(width, x2 + padding),
                        ]
                text, ocr_confidence = self._ocr_infer(crop)
                if os.environ.get("PLATE_OCR_VOTE_5") == "1":
                    from collections import Counter

                    variants = [
                        cv2.convertScaleAbs(crop, alpha=1, beta=15),
                        cv2.convertScaleAbs(crop, alpha=1, beta=-15),
                        cv2.convertScaleAbs(crop, alpha=1.15, beta=0),
                        cv2.convertScaleAbs(crop, alpha=0.85, beta=0),
                    ]
                    readings = [(text, ocr_confidence)] + [self._ocr_infer(v) for v in variants]
                    counts = Counter(t for t, _ in readings if t)
                    if counts:
                        best_count = max(counts.values())
                        tied = {t for t, n in counts.items() if n == best_count}
                        selected = text if text in tied else next(t for t, _ in readings if t in tied)
                        ocr_confidence = next(score for t, score in readings if t == selected)
                        text = selected
                detections.append(
                    {
                        "box": (x1, y1, x2, y2),
                        "text": text,
                        "ocr_conf": ocr_confidence,
                        "yolo_conf": float(box.conf[0].detach().cpu().item()),
                        "valid": bool(PLATE_RE.fullmatch(text)),
                    }
                )
        return detections, (time.perf_counter() - started) * 1000.0


def _filter_sticker_candidates(detections):
    """Discard thin invalid boxes below a horizontally aligned valid candidate."""

    def is_sticker(candidate):
        if candidate["valid"]:
            return False
        x1, y1, x2, y2 = candidate["box"]
        width, height = x2 - x1, y2 - y1
        if height <= 0 or width / height < 7:
            return False
        for other in detections:
            if not other["valid"]:
                continue
            ax1, ay1, ax2, ay2 = other["box"]
            other_height = ay2 - ay1
            overlap = max(0, min(x2, ax2) - max(x1, ax1)) / max(1, min(width, ax2 - ax1))
            if height < 0.55 * other_height and (y1 + y2) / 2 > (ay1 + ay2) / 2 and overlap >= 0.5:
                return True
        return False

    return [item for item in detections if not is_sticker(item)]


def _filter_upper_sticker_and_vent(detections, image_bgr):
    """Remove narrow aligned stickers and strongly vertically striped candidates.

    Keep invalid/partial candidates unless another detection has a valid plate format.
    Keep boxes touching the image bottom, where an actual plate may be cut off.
    """

    def should_remove(candidate):
        if candidate["valid"] or not any(other["valid"] for other in detections):
            return False
        x1, y1, x2, y2 = candidate["box"]
        width, height = x2 - x1, y2 - y1
        if width <= 0 or height <= 0 or y2 >= image_bgr.shape[0] - 2:
            return False
        crop = image_bgr[max(0, y1) : min(image_bgr.shape[0], y2), max(0, x1) : min(image_bgr.shape[1], x2)]
        if not crop.size:
            return False
        gray = cv2.resize(cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY), (240, 48))
        difference = np.abs(np.diff(gray.mean(axis=0)))
        peaks = int(
            ((difference[1:-1] > difference[:-2]) & (difference[1:-1] > difference[2:]) & (difference[1:-1] > 8)).sum()
        )
        if peaks >= 20:
            return True
        if width / height >= 5:
            for other in detections:
                if not other["valid"]:
                    continue
                a, b, c, e = other["box"]
                overlap = max(0, min(x2, c) - max(x1, a)) / max(1, min(width, c - a))
                if height < 0.65 * (e - b) and overlap >= 0.5 and (y2 <= b or y1 >= e):
                    return True
        return False

    return [item for item in detections if not should_remove(item)]


class PlateRecognizer:
    """Load once per worker; recognize BGR arrays or encoded image bytes."""

    def __init__(self, device="auto", confidence=0.20, models: ModelPaths | None = None):
        if not 0 < confidence <= 1:
            raise ValueError("confidence must be > 0 and <= 1")
        models = models or ModelPaths.from_environment()
        self.engine = InferenceEngine(
            models.detection,
            models.ocr,
            device=device,
            yolo_confidence=confidence,
            ocr_engine="crnn",
            row_path=models.row,
            character_path=models.character,
        )
        if self.engine.row_locator is None or self.engine.character_locator is None:
            raise RuntimeError("Required row or character model not loaded")
        self._lock = threading.Lock()

    def recognize(self, image_bgr):
        if (
            not isinstance(image_bgr, np.ndarray)
            or image_bgr.ndim != 3
            or image_bgr.shape[2] != 3
            or image_bgr.dtype != np.uint8
            or image_bgr.size == 0
        ):
            raise ValueError("image_bgr must be a nonempty HxWx3 uint8 BGR image")
        with self._lock:
            detections, elapsed_ms = self.engine.infer(image_bgr)
            detections = _filter_sticker_candidates(detections)
            detections = _filter_upper_sticker_and_vent(detections, image_bgr)
        return {
            "detections": [
                {
                    "box": list(d["box"]),
                    "text": d["text"],
                    "yolo_confidence": d["yolo_conf"],
                    "ocr_confidence": d["ocr_conf"],
                    "format_valid": d["valid"],
                }
                for d in detections
            ],
            "processing_ms": round(elapsed_ms, 2),
        }

    def recognize_bytes(self, data):
        image = cv2.imdecode(np.frombuffer(data, dtype=np.uint8), cv2.IMREAD_COLOR)
        if image is None:
            raise ValueError("Unsupported or damaged image")
        return self.recognize(image)

    def recognize_file(self, path):
        return self.recognize_bytes(Path(path).read_bytes())
