"""Use detected character geometry to prepare CRNN inputs in reading order."""

from pathlib import Path
from statistics import median

import cv2
import numpy as np
from ultralytics import YOLO

WEIGHTS = Path(__file__).resolve().parent / "assets" / "character_yolo11s.pt"


def _crop(image, boxes):
    height, width = image.shape[:2]
    pad = median(box[3] - box[1] for box in boxes) * 0.08
    x1, y1 = np.maximum(0, np.floor(boxes[:, :2].min(axis=0) - pad)).astype(int)
    x2, y2 = np.minimum((width, height), np.ceil(boxes[:, 2:].max(axis=0) + pad)).astype(int)
    return image[y1:y2, x1:x2]


def _prefix(image, boxes):
    chars = [_crop(image, box[None]) for box in boxes]
    height = max(char.shape[0] for char in chars)
    resized = [cv2.resize(char, (max(1, round(char.shape[1] * height / char.shape[0])), height)) for char in chars]
    gap = np.empty((height, max(2, height // 12), 3), dtype=image.dtype)
    gap[:] = chars[0][0, 0]
    return np.concatenate([resized[0], gap, resized[1]], axis=1)


def line_crops(image, boxes, *, recover_edge=False):
    boxes = np.asarray(boxes, dtype=float).reshape(-1, 4)
    if len(boxes) < 5:
        return []
    sizes = boxes[:, 2:] - boxes[:, :2]
    w, h = np.median(sizes, axis=0)
    if w <= 0 or h <= 0:
        return []
    boxes = boxes[((sizes >= np.array([0.29 * w, 0.28 * h])) & (sizes <= np.array([2.3 * w, 2.2 * h]))).all(axis=1)]
    if len(boxes) < 5:
        return []
    centers = (boxes[:, :2] + boxes[:, 2:]) / 2
    if np.ptp(centers[:, 0]) < 0.30 * image.shape[1]:
        return []
    dx = centers[:, None, 0] - centers[None, :, 0]
    dy = centers[:, None, 1] - centers[None, :, 1]
    near = (dx > 1.5 * w) & (np.abs(dy) < 0.31 * dx)
    slope = np.median(dy[near] / dx[near]) if near.any() else 0.0
    ys = centers[:, 1] - slope * centers[:, 0]
    left = np.argsort(centers[:, 0])
    if len(boxes) >= 7:
        prefix, body = left[:2], left[2:]
        x_gap = centers[body[0], 0] - max(centers[prefix, 0])
        if (
            np.ptp(centers[prefix, 0]) <= 0.66 * w
            and np.ptp(ys[prefix]) >= 0.25 * h
            and np.ptp(ys[body]) <= 0.65 * h
            and x_gap >= 0.18 * w
        ):
            prefix = prefix[np.argsort(centers[prefix, 1])]
            return [_prefix(image, boxes[prefix]), _crop(image, boxes[body])]
    order = np.argsort(ys)
    partitions = []
    for index in range(2, len(boxes) - 3):
        top, bottom = order[:index], order[index:]
        gap = ys[bottom[0]] - ys[top[-1]]
        if gap >= 0.54 * h and np.ptp(ys[top]) <= 0.6 * h and np.ptp(ys[bottom]) <= 0.6 * h:
            partitions.append((gap, top, bottom))
    if partitions:
        _, top, bottom = max(partitions, key=lambda part: part[0])
        return [_crop(image, boxes[top]), _crop(image, boxes[bottom])]
    if np.ptp(ys) > 0.8 * h:
        return []
    crop = _one_line_crop if recover_edge else _crop
    return [crop(image, boxes)]


def _one_line_crop(image, boxes):
    height, width = image.shape[:2]
    left, top = boxes[:, :2].min(axis=0)
    right, bottom = boxes[:, 2:].max(axis=0)
    char_height = median(box[3] - box[1] for box in boxes)
    char_width = median(box[2] - box[0] for box in boxes)
    pad = 0.08 * char_height
    # A wide side gap can contain a character missed by the detector.
    # Limit expansion to roughly one character and bound it by the plate crop.
    extra = 1.15 * char_width
    gap = 0.9 * char_width
    x1 = max(0, int(np.floor(left - (extra if left > gap else pad))))
    x2 = min(width, int(np.ceil(right + (extra if width - right > gap else pad))))
    y1 = max(0, int(np.floor(top - pad)))
    y2 = min(height, int(np.ceil(bottom + pad)))
    return image[y1:y2, x1:x2]


class CharacterLocator:
    def __init__(self, device):
        self.model = YOLO(str(WEIGHTS))
        self.device = device

    def locate(self, image, *, recover_edge=False):
        result = self.model.predict(
            image, imgsz=640, conf=0.15, iou=0.4, max_det=20, agnostic_nms=True, device=self.device, verbose=False
        )[0]
        return line_crops(image, result.boxes.xyxy.detach().cpu().numpy(), recover_edge=recover_edge)
