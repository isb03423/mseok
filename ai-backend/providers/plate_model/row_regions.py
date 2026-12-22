"""Detect line regions and arrange vertical prefixes for CRNN recognition."""

from collections import defaultdict
from pathlib import Path

import cv2
import numpy as np
from ultralytics import YOLO

WEIGHTS = Path(__file__).resolve().parent / "assets" / "row_detector_100ep.pt"


def row_crops(model, crop, device):
    result = model.predict(crop, imgsz=640, conf=0.25, iou=0.5, device=device, verbose=False)[0]
    h, w = crop.shape[:2]
    found = defaultdict(list)
    for box, conf, cls in zip(
        result.boxes.xyxy.cpu().numpy(), result.boxes.conf.cpu().numpy(), result.boxes.cls.cpu().numpy()
    ):
        x1, y1, x2, y2 = box
        x1, y1 = max(0, int(x1)), max(0, int(y1))
        x2, y2 = min(w, int(np.ceil(x2))), min(h, int(np.ceil(y2)))
        if x2 > x1 and y2 > y1:
            found[int(cls)].append((float(conf), (x1, y1, x2, y2)))
    best = {k: max(v, key=lambda p: p[0]) for k, v in found.items()}
    options = []
    if 0 in best:
        options.append((best[0][0], [0]))
    if 1 in best and 2 in best:
        a, b = best[1][1], best[2][1]
        if (a[1] + a[3]) < (b[1] + b[3]):
            options.append(((best[1][0] + best[2][0]) / 2, [1, 2]))
    if 3 in best and 4 in best:
        options.append(((best[3][0] + best[4][0]) / 2, [3, 4]))
    if not options:
        return [], "unresolved"
    _, classes = max(options, key=lambda p: p[0])
    crops = []
    for k in classes:
        x1, y1, x2, y2 = best[k][1]
        if k == 3:
            # Training transcriptions used two vertically stacked glyphs laid out horizontally.
            mid = (y1 + y2) // 2
            if mid <= y1 or mid >= y2:
                return [], "unresolved"
            pieces = []
            for ya, yb in [(y1, mid), (mid, y2)]:
                pad = max(1, round((yb - ya) * 0.08))
                pieces.append(crop[max(0, ya - pad) : min(h, yb + pad), max(0, x1 - pad) : min(w, x2 + pad)])
            height = max(p.shape[0] for p in pieces)
            pieces = [cv2.resize(p, (max(1, round(p.shape[1] * height / p.shape[0])), height)) for p in pieces]
            gap = np.empty((height, max(2, height // 12), 3), dtype=crop.dtype)
            gap[:] = pieces[0][0, 0]
            crops.append(np.concatenate([pieces[0], gap, pieces[1]], axis=1))
        else:
            pad = max(1, round((y2 - y1) * 0.08))
            crops.append(crop[max(0, y1 - pad) : min(h, y2 + pad), max(0, x1 - pad) : min(w, x2 + pad)])
    return crops, {(0,): "line", (1, 2): "two_lines", (3, 4): "vertical_prefix"}[tuple(classes)]


class RowLocator:
    def __init__(self, device):
        self.model = YOLO(str(WEIGHTS))
        self.device = "0" if str(device).startswith("cuda") else "cpu"

    def locate(self, image):
        crops, _ = row_crops(self.model, image, self.device)
        return crops
