"""Generate alternative line crops for conservative OCR-based selection."""

import re

import cv2
import numpy as np

VALID = re.compile(r"(?:[가-힣]{2,4}[0-9]{1,3}|[0-9]{2,3})[가-힣][0-9]{4}")


def alternatives(crop, row, base):
    options = [base]
    result = row.model.predict(crop, imgsz=640, conf=0.25, iou=0.5, device=row.device, verbose=False)[0].boxes
    h, w = crop.shape[:2]
    best = {}
    for b, c, k in zip(result.xyxy.cpu().numpy(), result.conf.cpu().numpy(), result.cls.cpu().numpy()):
        k = int(k)
        if k not in best or c > best[k][0]:
            best[k] = (float(c), b)
    groups = []
    if 0 in best:
        groups.append([0])
    if 1 in best and 2 in best and best[1][1][1] + best[1][1][3] < best[2][1][1] + best[2][1][3]:
        groups.append([1, 2])
    if 3 in best and 4 in best:
        groups.append([3, 4])

    def make(group, pad, split):
        out = []
        for k in group:
            x1, y1, x2, y2 = best[k][1]
            d = max(1, round((y2 - y1) * pad))
            x1, x2 = max(0, int(x1) - d), min(w, int(np.ceil(x2)) + d)
            y1, y2 = max(0, int(y1) - d), min(h, int(np.ceil(y2)) + d)
            if x2 <= x1 or y2 <= y1:
                return []
            if k == 3:
                mid = round(y1 + (y2 - y1) * split)
                if mid <= y1 or mid >= y2:
                    return []
                parts = [crop[y1:mid, x1:x2], crop[mid:y2, x1:x2]]
                height = max(p.shape[0] for p in parts)
                parts = [cv2.resize(p, (max(1, round(p.shape[1] * height / p.shape[0])), height)) for p in parts]
                gap = np.empty((height, max(2, height // 12), 3), dtype=crop.dtype)
                gap[:] = parts[0][0, 0]
                out.append(np.concatenate([parts[0], gap, parts[1]], axis=1))
            else:
                out.append(crop[y1:y2, x1:x2])
        return out

    for group in groups:
        for pad, split in (
            [(0.02, 0.5), (0.08, 0.42), (0.08, 0.58), (0.15, 0.5)]
            if group == [3, 4]
            else [(0, 0.5), (0.15, 0.5), (0.22, 0.5)]
        ):
            v = make(group, pad, split)
            if v:
                options.append(v)
    return options


def refine(crop, row, base, results, recognize_line):
    text = "".join(t for t, s in results)
    score = sum(s for t, s in results) / len(results)
    valid = bool(VALID.fullmatch(text))
    if valid and score >= 0.88:
        return text, min(s for t, s in results)
    best_text, best_score, best_valid = text, score, valid
    for group in alternatives(crop, row, base)[1:]:
        parts = [recognize_line(c) for c in group]
        candidate = "".join(t for t, s in parts)
        confidence = sum(s for t, s in parts) / len(parts)
        candidate_valid = bool(VALID.fullmatch(candidate))
        if candidate_valid and confidence + 0.15 * candidate_valid > best_score + 0.15 * best_valid:
            best_text, best_score, best_valid = candidate, confidence, candidate_valid
            best_parts = parts
    if best_score + 0.15 * best_valid >= score + 0.15 * valid + 0.12:
        return best_text, min(s for t, s in best_parts)
    return text, min(s for t, s in results)
