#!/usr/bin/env python
"""번호판 글자 인식(OCR) 모델: 불러오기, 전처리, 디코딩.

인식 방식(engine)은 세 가지다.
  crnn     과정 기본 CRNN(V5OCR) 또는 직접 만든 PyTorch OCR 모델
  paddle   PaddleOCR 인식 모델 (2.x / 3.x 모두, ONNX로 변환한 파일)
  easyocr  EasyOCR 인식 모델 (파인튜닝한 .pth 또는 ONNX로 변환한 파일)

읽을 수 있는 파일
  .onnx         ONNX 모델. 저장 도구(export_for_viewer.py)로 만들면 글자 목록·전처리
                설정(viewer_config)이 파일 안에 들어 있다. paddle2onnx 등으로 직접
                변환한 파일은 뷰어의 [인식 설정] 값을 쓴다.
  .pt (zip)     TorchScript + viewer_config.json (v2 저장 도구로 만든 파일)
  .pt / .pth    가중치(state_dict)만 저장한 파일. 과정 기본 V5OCR 구조 또는
                EasyOCR 기본 구조(VGG-BiLSTM-CTC)만 읽을 수 있다.

전처리는 각 라이브러리의 추론 코드와 같은 결과가 나오도록 맞췄다.
  PaddleOCR  BGR, 높이 48로 비율 유지 축소, 최소 너비 320까지 0으로 채움 (resize_norm_img)
  EasyOCR    흑백, 높이 64로 비율 유지 축소, 너비 = 올림(비율) x 64까지 마지막 열 반복 (AlignCollate)
"""

from __future__ import annotations

import copy
import json
import math
import re
import zipfile
from pathlib import Path

import cv2
import numpy as np
import torch
import torch.nn.functional as F
from PIL import Image
from torch import nn

from . import plate_crnn

ENGINE_LABELS = {"crnn": "CRNN", "paddle": "PaddleOCR", "easyocr": "EasyOCR"}
ENGINES = tuple(ENGINE_LABELS)

COURSE_CHARS = [
    "0",
    "1",
    "2",
    "3",
    "4",
    "5",
    "6",
    "7",
    "8",
    "9",
    "가",
    "거",
    "고",
    "구",
    "나",
    "너",
    "노",
    "누",
    "다",
    "더",
    "도",
    "두",
    "라",
    "러",
    "로",
    "루",
    "마",
    "머",
    "모",
    "무",
    "바",
    "배",
    "버",
    "보",
    "부",
    "사",
    "서",
    "소",
    "수",
    "아",
    "어",
    "오",
    "우",
    "자",
    "저",
    "조",
    "주",
    "하",
    "허",
    "호",
]
NUM_CLASSES = len(COURSE_CHARS) + 1

RESIZE_MODES = {
    plate_crnn.PREPROCESS: "번호판 CRNN (두 줄 자동 정렬)",
    plate_crnn.ROW_PREPROCESS: "번호판 CRNN (줄별 인식)",
    plate_crnn.COLOR_ROW_PREPROCESS: "번호판 CRNN (컬러 줄별 인식)",
    "stretch": "늘여서 맞추기 (높이 x 너비 고정)",
    "pad": "비율 유지 + 오른쪽 채우기 (너비 고정)",
    "paddle": "PaddleOCR 방식 (비율 유지, 최소 너비, 넓으면 늘림)",
    "easyocr": "EasyOCR 방식 (비율 유지, 너비 = 올림(비율) x 높이)",
}
PAD_MODES = {"zero": "0으로 채우기 (정규화 후 값 0)", "edge": "마지막 열 반복"}
CONFIDENCE_MODES = {"mean": "글자 확률 평균", "easyocr": "EasyOCR 방식"}

CONFIG_KEY = "viewer_config"  # ONNX metadata_props 키
TORCHSCRIPT_CONFIG = "viewer_config.json"  # v2 TorchScript _extra_files 이름

_PRESETS = {
    "crnn": {
        "engine": "crnn",
        "chars": COURSE_CHARS,
        "blank": 0,
        "decoder": "ctc",
        "height": 48,
        "width": 160,
        "channels": 3,
        "color": "RGB",
        "mean": 0.5,
        "std": 0.5,
        "resize": "stretch",
        "pad": "zero",
        "confidence": "mean",
        "ignore": [],
    },
    "paddle": {
        "engine": "paddle",
        "chars": [],
        "blank": 0,
        "decoder": "ctc",
        "height": 48,
        "width": 320,
        "channels": 3,
        "color": "BGR",
        "mean": 0.5,
        "std": 0.5,
        "resize": "paddle",
        "pad": "zero",
        "confidence": "mean",
        "ignore": [],
    },
    "easyocr": {
        "engine": "easyocr",
        "chars": [],
        "blank": 0,
        "decoder": "ctc",
        "height": 64,
        "width": 320,
        "channels": 1,
        "color": "RGB",
        "mean": 0.5,
        "std": 0.5,
        "resize": "easyocr",
        "pad": "edge",
        "confidence": "easyocr",
        "ignore": [],
    },
}

EXPORT_HINT = "'OCR모델_저장도구'의 저장 도구(export_for_viewer.py)로 ONNX 파일을 만들어 선택하세요."
PADDLE_RAW_HINT = (
    "PaddleOCR 모델 폴더의 파일(inference.pdmodel / inference.json / inference.pdiparams)은 "
    "뷰어에서 바로 열 수 없습니다.\n"
    "Colab에서 저장 도구의 export_paddleocr()로 ONNX 파일(.onnx)을 만든 뒤 그 파일을 선택하세요."
)


class OCRModelError(RuntimeError):
    """OCR 모델 파일을 뷰어에서 쓸 수 없을 때. 메시지는 사용자에게 그대로 보여 준다."""


def preset_config(engine: str) -> dict:
    """인식 방식별 기본 설정 (JSON으로 저장할 수 있는 dict)."""
    return copy.deepcopy(_PRESETS.get(engine, _PRESETS["crnn"]))


def _short_error(exc: BaseException, lines: int = 3) -> str:
    text = str(exc).strip().splitlines()
    return "\n".join(text[:lines]) if text else type(exc).__name__


# ---------------------------------------------------------------------------
# 모델 구조
# ---------------------------------------------------------------------------
class _STN(nn.Module):
    def __init__(self):
        super().__init__()
        self.localization = nn.Sequential(
            nn.Conv2d(3, 16, 7, padding=3),
            nn.BatchNorm2d(16),
            nn.MaxPool2d(2),
            nn.ReLU(True),
            nn.Conv2d(16, 32, 5, padding=2),
            nn.BatchNorm2d(32),
            nn.MaxPool2d(2),
            nn.ReLU(True),
            nn.Conv2d(32, 64, 3, padding=1),
            nn.BatchNorm2d(64),
            nn.ReLU(True),
        )
        self.fc_loc = nn.Sequential(
            nn.Linear(64 * 4 * 12, 128),
            nn.ReLU(True),
            nn.Linear(128, 64),
            nn.ReLU(True),
            nn.Linear(64, 6),
        )
        self.fc_loc[-1].weight.data.zero_()
        self.fc_loc[-1].bias.data.copy_(torch.tensor([1, 0, 0, 0, 1, 0], dtype=torch.float))

    def forward(self, x):
        xs = self.localization(x)
        xs = F.interpolate(xs, size=(4, 12), mode="bilinear", align_corners=False)
        theta = self.fc_loc(xs.flatten(1)).view(-1, 2, 3)
        grid = F.affine_grid(theta, x.size(), align_corners=False)
        return F.grid_sample(x, grid, align_corners=False)


class _Backbone(nn.Module):
    def __init__(self):
        super().__init__()

        def block(in_channels, out_channels, pool):
            return nn.Sequential(
                nn.Conv2d(in_channels, out_channels, 3, padding=1),
                nn.BatchNorm2d(out_channels),
                nn.ReLU(True),
                nn.Conv2d(out_channels, out_channels, 3, padding=1),
                nn.BatchNorm2d(out_channels),
                nn.ReLU(True),
                nn.MaxPool2d(pool),
            )

        self.b1 = block(3, 64, (2, 2))
        self.b2 = block(64, 128, (2, 2))
        self.b3 = block(128, 256, (2, 1))
        self.b4 = block(256, 512, (6, 1))

    def forward(self, x):
        return self.b4(self.b3(self.b2(self.b1(x))))


class _ChannelAttention(nn.Module):
    def __init__(self, channels, reduction=16):
        super().__init__()
        self.avg_pool = nn.AdaptiveAvgPool2d(1)
        self.max_pool = nn.AdaptiveMaxPool2d(1)
        self.fc = nn.Sequential(
            nn.Conv2d(channels, channels // reduction, 1, bias=False),
            nn.ReLU(True),
            nn.Conv2d(channels // reduction, channels, 1, bias=False),
        )

    def forward(self, x):
        return x * torch.sigmoid(self.fc(self.avg_pool(x)) + self.fc(self.max_pool(x)))


class _SpatialAttention(nn.Module):
    def __init__(self):
        super().__init__()
        self.conv = nn.Conv2d(2, 1, 7, padding=3)

    def forward(self, x):
        avg = torch.mean(x, 1, keepdim=True)
        maximum, _ = torch.max(x, 1, keepdim=True)
        return x * torch.sigmoid(self.conv(torch.cat([avg, maximum], 1)))


class _CBAM(nn.Module):
    def __init__(self, channels):
        super().__init__()
        self.ca = _ChannelAttention(channels)
        self.sa = _SpatialAttention()

    def forward(self, x):
        return self.sa(self.ca(x))


class V5OCR(nn.Module):
    """과정 기본 OCR(ocr_best.pt)을 학습할 때 사용한 네트워크와 같은 키 구조."""

    def __init__(self, num_classes=NUM_CLASSES):
        super().__init__()
        self.stn = _STN()
        self.backbone = _Backbone()
        self.cbam = _CBAM(512)
        self.bilstm = nn.LSTM(512, 256, 2, bidirectional=True, batch_first=True, dropout=0.1)
        self.classifier = nn.Linear(512, num_classes)

    def forward(self, x):
        x = self.stn(x)
        x = self.backbone(x)
        x = self.cbam(x)
        x = x.squeeze(2).permute(0, 2, 1)
        x, _ = self.bilstm(x)
        return self.classifier(x)


# EasyOCR 기본 인식 구조(None-VGG-BiLSTM-CTC). easyocr/model/vgg_model.py, modules.py와
# 같은 키 구조다. (EasyOCR, Apache License 2.0)
class _EasyVGGFeatureExtractor(nn.Module):
    def __init__(self, input_channel, output_channel=256):
        super().__init__()
        oc = [output_channel // 8, output_channel // 4, output_channel // 2, output_channel]
        self.ConvNet = nn.Sequential(
            nn.Conv2d(input_channel, oc[0], 3, 1, 1),
            nn.ReLU(True),
            nn.MaxPool2d(2, 2),
            nn.Conv2d(oc[0], oc[1], 3, 1, 1),
            nn.ReLU(True),
            nn.MaxPool2d(2, 2),
            nn.Conv2d(oc[1], oc[2], 3, 1, 1),
            nn.ReLU(True),
            nn.Conv2d(oc[2], oc[2], 3, 1, 1),
            nn.ReLU(True),
            nn.MaxPool2d((2, 1), (2, 1)),
            nn.Conv2d(oc[2], oc[3], 3, 1, 1, bias=False),
            nn.BatchNorm2d(oc[3]),
            nn.ReLU(True),
            nn.Conv2d(oc[3], oc[3], 3, 1, 1, bias=False),
            nn.BatchNorm2d(oc[3]),
            nn.ReLU(True),
            nn.MaxPool2d((2, 1), (2, 1)),
            nn.Conv2d(oc[3], oc[3], 2, 1, 0),
            nn.ReLU(True),
        )

    def forward(self, x):
        return self.ConvNet(x)


class _EasyBidirectionalLSTM(nn.Module):
    def __init__(self, input_size, hidden_size, output_size):
        super().__init__()
        self.rnn = nn.LSTM(input_size, hidden_size, bidirectional=True, batch_first=True)
        self.linear = nn.Linear(hidden_size * 2, output_size)

    def forward(self, x):
        recurrent, _ = self.rnn(x)
        return self.linear(recurrent)


class EasyOCRModel(nn.Module):
    def __init__(self, input_channel, output_channel, hidden_size, num_class):
        super().__init__()
        self.FeatureExtraction = _EasyVGGFeatureExtractor(input_channel, output_channel)
        self.AdaptiveAvgPool = nn.AdaptiveAvgPool2d((None, 1))
        self.SequenceModeling = nn.Sequential(
            _EasyBidirectionalLSTM(output_channel, hidden_size, hidden_size),
            _EasyBidirectionalLSTM(hidden_size, hidden_size, hidden_size),
        )
        self.Prediction = nn.Linear(hidden_size, num_class)

    def forward(self, x, text=None):
        visual = self.FeatureExtraction(x)
        visual = self.AdaptiveAvgPool(visual.permute(0, 3, 1, 2)).squeeze(3)
        contextual = self.SequenceModeling(visual)
        return self.Prediction(contextual.contiguous())


# ---------------------------------------------------------------------------
# 설정
# ---------------------------------------------------------------------------
def _parse_numbers(value, channels: int, name: str) -> np.ndarray:
    if isinstance(value, str):
        value = [part for part in re.split(r"[,\s]+", value.strip()) if part]
    try:
        values = np.asarray(value, dtype=np.float32).reshape(-1)
    except (TypeError, ValueError):
        raise OCRModelError(f"OCR 설정 오류: {name} 값을 숫자로 읽을 수 없습니다: {value}") from None
    if values.size not in (1, channels):
        raise OCRModelError(f"OCR 설정 오류: {name} 값 개수({values.size})가 채널 수({channels})와 맞지 않습니다.")
    return np.broadcast_to(values, (channels,)).copy()


def normalize_config(raw: dict, engine: str = "crnn") -> dict:
    """저장된 설정이나 화면에서 입력한 설정을 검사하고 빠진 값은 인식 방식 기본값으로 채운다."""

    def fail(message):
        raise OCRModelError(f"OCR 설정 오류: {message}")

    raw = dict(raw or {})
    engine = str(raw.get("engine") or engine).lower()
    if engine not in ENGINE_LABELS:
        engine = "crnn"
    merged = preset_config(engine)
    merged.update({key: value for key, value in raw.items() if value is not None})
    if "resize" not in raw and engine == "crnn":
        merged["resize"] = "stretch"

    chars = merged.get("chars")
    chars = list(chars) if isinstance(chars, str) else chars
    if not isinstance(chars, list) or not all(isinstance(c, str) for c in chars):
        fail("글자 목록(chars)이 올바르지 않습니다.")
    decoder = str(merged.get("decoder", "ctc")).lower()
    if decoder not in ("ctc", "position"):
        fail(f"decoder는 'ctc' 또는 'position'이어야 합니다: {decoder}")
    try:
        height, width = int(merged["height"]), int(merged["width"])
        channels = int(merged.get("channels", 3))
    except (KeyError, TypeError, ValueError):
        fail("입력 크기(height, width, channels)가 없습니다.")
    if height <= 0 or width <= 0 or channels not in (1, 3):
        fail(f"입력 크기가 올바르지 않습니다: {width}x{height}, 채널 {channels}")
    color = str(merged.get("color", "RGB")).upper()
    if color not in ("RGB", "BGR"):
        fail(f"color는 'RGB' 또는 'BGR'이어야 합니다: {color}")
    resize = str(merged.get("resize", "stretch")).lower()
    if resize not in RESIZE_MODES:
        fail(f"resize는 {', '.join(RESIZE_MODES)} 중 하나여야 합니다: {resize}")
    pad = str(merged.get("pad", "zero")).lower()
    if pad not in PAD_MODES:
        fail(f"pad는 'zero' 또는 'edge'여야 합니다: {pad}")
    confidence = str(merged.get("confidence", "mean")).lower()
    if confidence not in CONFIDENCE_MODES:
        confidence = "mean"
    mean = _parse_numbers(merged.get("mean", 0.5), channels, "mean")
    std = _parse_numbers(merged.get("std", 0.5), channels, "std")
    if np.any(std == 0):
        fail("std에 0이 있습니다.")
    blank = merged.get("blank", 0)
    if decoder == "ctc":
        blank = len(chars) if str(blank).lower() == "last" else int(blank)
        if not 0 <= blank <= len(chars):
            fail(f"blank 번호({blank})는 0~{len(chars)} 사이여야 합니다.")
    else:
        blank = None
    ignore = merged.get("ignore") or []
    ignore = list(ignore) if isinstance(ignore, (list, tuple, str)) else []

    clean = {
        "engine": engine,
        "chars": chars,
        "blank": blank if blank is not None else 0,
        "decoder": decoder,
        "height": height,
        "width": width,
        "channels": channels,
        "color": color,
        "mean": [float(v) for v in mean],
        "std": [float(v) for v in std],
        "resize": resize,
        "pad": pad,
        "confidence": confidence,
        "ignore": ignore,
    }
    info = raw.get("info")
    config = dict(clean)
    config.update(
        {
            "raw": clean,
            "info": info if isinstance(info, dict) else {},
            "mean_array": mean,
            "std_array": std,
        }
    )
    _build_index(config)
    return config


def _build_index(config: dict) -> None:
    chars = config["chars"]
    if config["decoder"] == "ctc":
        idx2char = list(chars)
        idx2char.insert(config["blank"], None)
    else:
        idx2char = list(chars)
    config["idx2char"] = idx2char
    config["num_classes"] = len(idx2char)
    ignore = set(config.get("ignore") or [])
    config["ignore_index"] = [i for i, c in enumerate(idx2char) if c is not None and c in ignore]


def config_summary(config: dict) -> str:
    """사람이 읽는 한 줄 요약."""
    count = sum(1 for c in config["chars"] if c) - (1 if config.get("space_added") else 0)
    color = "흑백" if config["channels"] == 1 else f"컬러({config['color']})"
    if config["resize"] == "stretch":
        size = f"{config['width']}x{config['height']}"
    elif config["resize"] == "easyocr":
        size = f"높이 {config['height']}"
    else:
        size = f"{config['width']}x{config['height']} 비율 유지"
    return f"글자 {count}자 · {size} {color}"


# ---------------------------------------------------------------------------
# 전처리 / 후처리
# ---------------------------------------------------------------------------
def _easyocr_resize(gray: np.ndarray, height: int) -> tuple[np.ndarray, int]:
    """EasyOCR utils.get_image_list + AlignCollate와 같은 크기 조정. (이미지, 채울 너비)"""
    h, w = gray.shape[:2]
    ratio = w / float(h)
    if ratio < 1.0:
        max_ratio = 1.0 / ratio
        # EasyOCR은 interpolation에 Image.LANCZOS(=1)를 넘기는데, OpenCV에서 1은 INTER_LINEAR다.
        first = cv2.resize(gray, (height, int(height * max_ratio)), interpolation=cv2.INTER_LINEAR)
    else:
        max_ratio = ratio
        first = cv2.resize(gray, (max(1, int(height * ratio)), height), interpolation=cv2.INTER_LINEAR)
    target = int(math.ceil(max_ratio) * height)
    first_h, first_w = first.shape[:2]
    second_ratio = first_w / float(first_h)
    resized_w = min(math.ceil(height * second_ratio), target)
    if (resized_w, height) != (first_w, first_h):
        first = np.asarray(Image.fromarray(first).resize((resized_w, height), Image.BICUBIC))
    return first, target


def preprocess(crop_bgr: np.ndarray, config: dict, fixed_width: int | None = None) -> np.ndarray:
    """번호판 이미지(BGR) → 모델 입력 (1, C, H, W) float32."""
    height, channels = config["height"], config["channels"]
    mode = config["resize"]
    if crop_bgr.ndim == 2:
        crop_bgr = cv2.cvtColor(crop_bgr, cv2.COLOR_GRAY2BGR)

    if mode in (plate_crnn.PREPROCESS, plate_crnn.ROW_PREPROCESS, plate_crnn.COLOR_ROW_PREPROCESS):
        rgb = Image.fromarray(cv2.cvtColor(crop_bgr, cv2.COLOR_BGR2RGB))
        tensor = (
            plate_crnn.color_row_tensor(rgb)
            if mode == plate_crnn.COLOR_ROW_PREPROCESS
            else plate_crnn.row_tensor(rgb)
            if mode == plate_crnn.ROW_PREPROCESS
            else plate_crnn.preprocess(rgb)[0]
        )
        return tensor.unsqueeze(0).numpy()

    def convert_color(image):
        if channels == 1:
            return cv2.cvtColor(image, cv2.COLOR_BGR2GRAY)
        return cv2.cvtColor(image, cv2.COLOR_BGR2RGB) if config["color"] == "RGB" else image

    if mode == "stretch":
        # v1/v2 뷰어와 같은 순서(크기 조정 → 색 변환)를 유지해 기존 모델 결과가 바뀌지 않게 한다.
        target = fixed_width or config["width"]
        resized = convert_color(cv2.resize(crop_bgr, (target, height), interpolation=cv2.INTER_LINEAR))
    elif mode == "easyocr":
        resized, target = _easyocr_resize(convert_color(crop_bgr), height)
        if fixed_width:
            target = fixed_width
            if resized.shape[1] > target:
                resized = cv2.resize(resized, (target, height), interpolation=cv2.INTER_LINEAR)
    else:
        image = convert_color(crop_bgr)
        ratio = image.shape[1] / float(image.shape[0])
        if mode == "paddle":
            target = int(height * max(config["width"] / float(height), ratio))
        else:
            target = config["width"]
        if fixed_width:
            target = fixed_width
        needed = math.ceil(height * ratio)
        resized_w = max(1, min(needed, target))
        resized = cv2.resize(image, (resized_w, height), interpolation=cv2.INTER_LINEAR)

    array = resized.astype(np.float32)
    if array.ndim == 2:
        array = array[:, :, None]
    array = (array / 255.0 - config["mean_array"]) / config["std_array"]
    array = array.transpose(2, 0, 1)
    missing = target - array.shape[2]
    if missing > 0:
        if config["pad"] == "edge":
            filler = np.repeat(array[:, :, -1:], missing, axis=2)
        else:
            filler = np.zeros((array.shape[0], height, missing), dtype=np.float32)
        array = np.concatenate([array, filler], axis=2)
    return np.ascontiguousarray(array[None], dtype=np.float32)


def _scores_2d(output, class_counts: set[int]) -> np.ndarray:
    """모델 출력을 (시간 또는 글자 자리, 클래스) 모양으로 맞춘다."""
    if isinstance(output, (tuple, list)) and output:
        output = output[0]
    if isinstance(output, torch.Tensor):
        output = output.detach().float().cpu().numpy()
    scores = np.asarray(output, dtype=np.float32)
    shape = scores.shape
    if scores.ndim == 3:
        if scores.shape[0] == 1:
            scores = scores[0]
        elif scores.shape[1] == 1:
            scores = scores[:, 0]
    if scores.ndim != 2:
        raise OCRModelError(f"OCR 모델 출력 모양 {shape}을 해석할 수 없습니다. (1, 시간, 클래스) 모양이어야 합니다.")
    if scores.shape[1] not in class_counts and scores.shape[0] in class_counts:
        scores = scores.T
    return scores


def _to_probabilities(scores: np.ndarray, config: dict) -> np.ndarray:
    scores = scores.astype(np.float32)
    is_probability = (
        scores.min() >= -1e-6 and scores.max() <= 1.0 + 1e-6 and np.allclose(scores.sum(axis=1), 1.0, atol=1e-3)
    )
    if not is_probability:
        shifted = scores - scores.max(axis=1, keepdims=True)
        exp = np.exp(shifted)
        scores = exp / exp.sum(axis=1, keepdims=True)
    if config["ignore_index"]:
        scores = scores.copy()
        scores[:, config["ignore_index"]] = 0.0
        scores = scores / np.maximum(scores.sum(axis=1, keepdims=True), 1e-12)
    return scores


def decode(probabilities: np.ndarray, config: dict) -> tuple[str, float]:
    idx2char = config["idx2char"]
    ctc = config["decoder"] == "ctc"
    indices = probabilities.argmax(axis=1)
    best = probabilities.max(axis=1)
    chars, confidences, previous = [], [], -1
    for index, probability in zip(indices.tolist(), best.tolist()):
        char = idx2char[index]
        if char and (not ctc or index != previous):
            chars.append(char)
            confidences.append(probability)
        previous = index
    if config["confidence"] == "easyocr" and ctc:
        # EasyOCR recognizer_predict: blank가 아닌 모든 시점의 최대 확률로 custom_mean을 계산한다.
        selected = best[indices != config["blank"]]
        confidence = float(selected.prod() ** (2.0 / math.sqrt(len(selected)))) if len(selected) else 0.0
    else:
        confidence = float(np.mean(confidences)) if confidences else 0.0
    return "".join(chars), confidence


# ---------------------------------------------------------------------------
# 실행기
# ---------------------------------------------------------------------------
class _TorchRunner:
    backend = "PyTorch"

    def __init__(self, module: nn.Module, device: torch.device):
        self.module = module.to(device).eval()
        self.device = device

    def __call__(self, batch: np.ndarray) -> np.ndarray:
        with torch.inference_mode():
            output = self.module(torch.from_numpy(batch).to(self.device))
        if isinstance(output, (tuple, list)):
            output = output[0]
        return output.detach().float().cpu().numpy()


class _OnnxRunner:
    backend = "ONNX"

    def __init__(self, session):
        self.session = session
        model_input = session.get_inputs()[0]
        self.input_name = model_input.name
        self.dtype = np.float16 if "float16" in model_input.type else np.float32

    def __call__(self, batch: np.ndarray) -> np.ndarray:
        output = self.session.run(None, {self.input_name: batch.astype(self.dtype, copy=False)})[0]
        return np.asarray(output, dtype=np.float32)


class OCRModel:
    """불러온 OCR 모델. recognize()로 번호판 이미지 한 장을 읽는다."""

    def __init__(self, runner, config: dict, description: str, source: str, fixed_width: int | None = None):
        self.runner = runner
        self.config = config
        self.description = description
        self.source = source
        self.fixed_width = fixed_width

    def scores(self, crop_bgr: np.ndarray) -> np.ndarray:
        batch = preprocess(crop_bgr, self.config, self.fixed_width)
        return _scores_2d(self.runner(batch), {self.config["num_classes"]})

    def recognize_line(self, crop_bgr: np.ndarray) -> tuple[str, float]:
        probabilities = _to_probabilities(self.scores(crop_bgr), self.config)
        return decode(probabilities, self.config)

    def recognize(self, crop_bgr: np.ndarray) -> tuple[str, float]:
        if self.config["resize"] in (plate_crnn.ROW_PREPROCESS, plate_crnn.COLOR_ROW_PREPROCESS):
            rgb = Image.fromarray(cv2.cvtColor(crop_bgr, cv2.COLOR_BGR2RGB) if crop_bgr.ndim == 3 else crop_bgr)
            boundary = plate_crnn.line_boundary(rgb)
            if boundary is not None:
                top, top_score = self.recognize_line(crop_bgr[:boundary])
                bottom, bottom_score = self.recognize_line(crop_bgr[boundary:])
                return top + bottom, min(top_score, bottom_score)
        return self.recognize_line(crop_bgr)


# ---------------------------------------------------------------------------
# 파일 읽기
# ---------------------------------------------------------------------------
def _is_torchscript_file(path: Path) -> bool:
    try:
        with zipfile.ZipFile(path) as archive:
            return any(name.endswith("/constants.pkl") or "/code/" in name for name in archive.namelist())
    except (zipfile.BadZipFile, OSError):
        return False


def _extract_state_dict(checkpoint) -> tuple[dict, dict]:
    metadata = checkpoint if isinstance(checkpoint, dict) else {}
    if isinstance(checkpoint, dict):
        for key in ("model", "state_dict", "model_state_dict", "net"):
            value = checkpoint.get(key)
            if isinstance(value, dict) and value and all(isinstance(k, str) for k in value):
                return value, metadata
        if (
            checkpoint
            and all(isinstance(key, str) for key in checkpoint)
            and any(isinstance(value, torch.Tensor) for value in checkpoint.values())
        ):
            return checkpoint, metadata
    raise OCRModelError(f"OCR 체크포인트에서 가중치(state_dict)를 찾을 수 없습니다.\n{EXPORT_HINT}")


def _strip_module_prefix(state_dict: dict) -> dict:
    if state_dict and all(key.startswith("module.") for key in state_dict):
        return {key[7:]: value for key, value in state_dict.items()}
    return state_dict


def _parse_config_text(text: str, where: str) -> dict:
    try:
        value = json.loads(text)
    except ValueError as exc:
        raise OCRModelError(f"{where}에 저장된 OCR 설정을 읽을 수 없습니다: {exc}") from exc
    if not isinstance(value, dict):
        raise OCRModelError(f"{where}에 저장된 OCR 설정 형식이 올바르지 않습니다.")
    return value


def _load_onnx(path: Path):
    try:
        import onnxruntime as ort
    except ImportError as exc:
        raise OCRModelError(
            "ONNX 모델을 읽는 onnxruntime이 설치되어 있지 않습니다.\npip install onnxruntime 으로 설치하세요."
        ) from exc
    options = ort.SessionOptions()
    options.log_severity_level = 3
    try:
        session = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
    except Exception as exc:
        raise OCRModelError(
            f"ONNX 파일을 열 수 없습니다. 파일이 손상되었거나 ONNX 모델이 아닙니다.\n\n(세부 오류) {_short_error(exc)}"
        ) from exc
    inputs = session.get_inputs()
    if len(inputs) != 1:
        names = ", ".join(i.name for i in inputs)
        raise OCRModelError(
            f"입력이 {len(inputs)}개인 ONNX 모델입니다({names}). 이미지 한 장만 입력받는 인식 모델이어야 합니다."
        )
    shape = list(inputs[0].shape)
    if len(shape) != 4:
        raise OCRModelError(f"ONNX 모델 입력 모양 {shape}이 (배치, 채널, 높이, 너비)가 아닙니다.")
    static = [dim if isinstance(dim, int) and dim > 0 else None for dim in shape]
    metadata = session.get_modelmeta().custom_metadata_map or {}
    file_config = _parse_config_text(metadata[CONFIG_KEY], "ONNX 파일") if CONFIG_KEY in metadata else None
    return _OnnxRunner(session), file_config, static


def _sibling_easyocr_config(path: Path) -> dict | None:
    """EasyOCR 사용자 모델 규칙(custom.pth + custom.yaml)의 yaml에서 글자 목록과 높이를 읽는다."""
    for candidate in (path.with_suffix(".yaml"), path.with_suffix(".yml")):
        if not candidate.is_file():
            continue
        try:
            import yaml

            data = yaml.safe_load(candidate.read_text(encoding="utf-8")) or {}
        except Exception as exc:
            raise OCRModelError(
                f"EasyOCR 설정 파일을 읽을 수 없습니다: {candidate.name}\n({_short_error(exc)})"
            ) from exc
        chars = data.get("character_list")
        if not chars and any(key in data for key in ("number", "symbol", "lang_char")):
            lang_char = data.get("lang_char", "")
            chars = (
                str(data.get("number", ""))
                + str(data.get("symbol", ""))
                + ("" if str(lang_char) == "None" else str(lang_char))
            )
        config = {"engine": "easyocr", "chars": list(str(chars)) if chars else []}
        if data.get("imgH"):
            config["height"] = int(data["imgH"])
        return config
    return None


def _load_checkpoint(path: Path, engine: str, device: torch.device):
    try:
        checkpoint = torch.load(str(path), map_location="cpu", weights_only=False)
    except (AttributeError, ModuleNotFoundError, ImportError) as exc:
        raise OCRModelError(
            "모델 객체를 통째로 저장한 파일이라 모델 코드 없이는 열 수 없습니다.\n"
            f"{EXPORT_HINT}\n\n(세부 오류) {_short_error(exc)}"
        ) from exc
    except Exception as exc:
        raise OCRModelError(f"OCR 모델 파일을 열 수 없습니다.\n\n(세부 오류) {_short_error(exc)}") from exc
    if isinstance(checkpoint, dict) and ("train_args" in checkpoint or isinstance(checkpoint.get("model"), nn.Module)):
        raise OCRModelError("YOLO(ultralytics) 모델 파일입니다. OCR 칸에는 OCR 모델을 선택하세요.")
    if isinstance(checkpoint, nn.Module):
        raise OCRModelError(f"모델 객체를 통째로 저장한 파일입니다.\n{EXPORT_HINT}")
    state_dict, metadata = _extract_state_dict(checkpoint)
    state_dict = _strip_module_prefix(state_dict)

    if metadata.get("preprocess") in (
        plate_crnn.PREPROCESS,
        plate_crnn.ROW_PREPROCESS,
        plate_crnn.COLOR_ROW_PREPROCESS,
    ):
        chars = list(metadata["chars"])
        model = plate_crnn.CRNN(
            len(chars) + 1, channels=3 if metadata["preprocess"] == plate_crnn.COLOR_ROW_PREPROCESS else 1
        )
        model.load_state_dict(state_dict, strict=True)
        config = {
            "engine": "crnn",
            "chars": chars,
            "blank": metadata["blank"],
            "channels": 3 if metadata["preprocess"] == plate_crnn.COLOR_ROW_PREPROCESS else 1,
            "height": plate_crnn.HEIGHT,
            "width": plate_crnn.WIDTH,
            "resize": metadata["preprocess"],
            "info": {"epoch": metadata.get("epoch")},
        }
        return _TorchRunner(model, device), config, "번호판 CRNN"

    if "FeatureExtraction.ConvNet.0.weight" in state_dict and "Prediction.weight" in state_dict:
        try:
            first = state_dict["FeatureExtraction.ConvNet.0.weight"]
            model = EasyOCRModel(
                input_channel=int(first.shape[1]),
                output_channel=int(first.shape[0]) * 8,
                hidden_size=int(state_dict["SequenceModeling.0.rnn.weight_hh_l0"].shape[1]),
                num_class=int(state_dict["Prediction.weight"].shape[0]),
            )
            model.load_state_dict(state_dict, strict=True)
        except (KeyError, RuntimeError) as exc:
            raise OCRModelError(
                "EasyOCR 기본 구조(VGG-BiLSTM-CTC)와 다른 EasyOCR 모델입니다.\n"
                f"{EXPORT_HINT} (export_easyocr)\n\n(세부 오류) {_short_error(exc, 2)}"
            ) from exc
        return _TorchRunner(model, device), _sibling_easyocr_config(path), "EasyOCR 가중치"
    if any(key.startswith("FeatureExtraction.") for key in state_dict):
        raise OCRModelError(
            f"EasyOCR 기본 구조(VGG-BiLSTM-CTC)가 아닌 EasyOCR 모델입니다.\n{EXPORT_HINT} (export_easyocr)"
        )

    model = V5OCR(NUM_CLASSES)
    try:
        model.load_state_dict(state_dict, strict=True)
    except RuntimeError as exc:
        found = re.search(r"classifier\.weight: copying a param with shape torch\.Size\(\[(\d+), ", str(exc))
        reason = (
            f"출력 개수가 {found.group(1)}개입니다(과정 기본 모델은 글자 50자 + blank = {NUM_CLASSES}개)."
            if found
            else "모델 구조가 과정 기본 OCR 구조(V5OCR)와 다릅니다."
        )
        raise OCRModelError(
            f"가중치만 저장된 OCR 파일은 과정 기본 OCR 구조에서만 쓸 수 있는데, {reason}\n"
            f"구조나 글자 목록을 바꾼 모델은 {EXPORT_HINT}\n\n(세부 오류) {_short_error(exc, 2)}"
        ) from exc
    file_config = preset_config("crnn")
    file_config["info"] = {"epoch": metadata.get("epoch")} if metadata.get("epoch") is not None else {}
    return _TorchRunner(model, device), file_config, "과정 기본 CRNN"


def _load_torchscript(path: Path, device: torch.device):
    extra = {TORCHSCRIPT_CONFIG: ""}
    try:
        module = torch.jit.load(str(path), map_location="cpu", _extra_files=extra)
    except Exception as exc:
        raise OCRModelError(
            "OCR 모델 파일을 열 수 없습니다. 파일이 손상되었거나, 뷰어"
            f"(PyTorch {torch.__version__.split('+')[0]})가 지원하지 않는 방식으로 저장되었습니다.\n\n"
            f"(세부 오류) {_short_error(exc)}"
        ) from exc
    config = _parse_config_text(extra[TORCHSCRIPT_CONFIG], "TorchScript 파일") if extra[TORCHSCRIPT_CONFIG] else None
    if config is not None:
        config.setdefault("engine", "crnn")
        config.setdefault("resize", "stretch")
    return _TorchRunner(module, device), config


def _class_counts(config: dict) -> set[int]:
    counts = {config["num_classes"]}
    if config["engine"] == "paddle" and config["decoder"] == "ctc":
        counts.add(config["num_classes"] + 1)  # use_space_char: 마지막에 공백 한 칸
    return counts


def _fit_classes(config: dict, scores: np.ndarray) -> None:
    """출력 클래스 수와 글자 목록을 맞춘다. PaddleOCR은 공백 문자(use_space_char)를 자동으로 붙인다."""
    found = scores.shape[1]
    if found == config["num_classes"]:
        return
    # PaddleOCR(BaseRecLabelDecode)은 사전에 공백이 이미 있어도 use_space_char이면 끝에 공백을 하나 더 붙인다.
    if config["engine"] == "paddle" and config["decoder"] == "ctc" and found == config["num_classes"] + 1:
        config["chars"] = list(config["chars"]) + [" "]
        config["raw"]["chars"] = config["chars"]
        config["space_added"] = True
        _build_index(config)
        return
    if not config["chars"]:
        raise OCRModelError(
            "글자 목록이 비어 있습니다. [인식 설정]에서 글자 목록을 입력하거나 "
            "글자 사전 파일(PaddleOCR dict.txt, EasyOCR yaml)을 불러오세요."
        )
    blank_note = " + blank 1개" if config["decoder"] == "ctc" else ""
    raise OCRModelError(
        f"모델 출력 클래스 수({found})가 글자 목록과 맞지 않습니다. "
        f"지금 글자 목록으로는 {config['num_classes']}개(글자 {len(config['chars'])}자{blank_note})여야 합니다.\n"
        "학습에 쓴 글자 목록(사전 파일)을 [인식 설정]에서 지정했는지 확인하세요."
    )


def load_ocr_model(
    path,
    engine: str = "crnn",
    user_config: dict | None = None,
    prefer_file_config: bool = True,
    device: torch.device | str = "cpu",
) -> OCRModel:
    """OCR 모델 파일을 열어 OCRModel을 돌려준다.

    파일 안에 설정이 있고 prefer_file_config=True이면 그 설정을, 아니면 user_config
    (뷰어의 [인식 설정] 값, 없으면 인식 방식 기본값)을 쓴다.
    """
    path = Path(path)
    device = torch.device(device)
    engine = engine if engine in ENGINE_LABELS else "crnn"
    lower = path.name.lower()
    if path.suffix.lower() in (".pdmodel", ".pdiparams", ".pdparams", ".info") or (
        lower.startswith("inference.") and path.suffix.lower() in (".json", ".yml", ".yaml")
    ):
        raise OCRModelError(PADDLE_RAW_HINT)
    if path.suffix.lower() in (".txt", ".yaml", ".yml", ".json"):
        raise OCRModelError(
            "글자 사전·설정 파일입니다. 모델 파일(.onnx / .pt / .pth)을 선택하고, "
            "글자 사전은 [인식 설정]에서 불러오세요."
        )

    static = [None, None, None, None]
    kind = ""
    if path.suffix.lower() == ".onnx":
        runner, file_config, static = _load_onnx(path)
        kind = "ONNX"
    elif _is_torchscript_file(path):
        runner, file_config = _load_torchscript(path, device)
        kind = "TorchScript"
    else:
        runner, file_config, kind = _load_checkpoint(path, engine, device)

    if file_config is not None and prefer_file_config:
        raw, source = file_config, "파일 설정"
        if kind == "EasyOCR 가중치":
            # yaml에는 글자 목록과 높이만 있으므로 나머지는 EasyOCR 기본값을 쓴다.
            raw = dict(preset_config("easyocr"), **{k: v for k, v in file_config.items() if v})
            source = "yaml 설정"
    else:
        raw, source = (user_config or preset_config(engine)), "뷰어 설정"
        raw = dict(raw, engine=engine)
    config = normalize_config(raw, engine)
    if kind == "과정 기본 CRNN" and source == "파일 설정":
        source = "과정 기본 설정"

    channels, height, width = static[1], static[2], static[3]
    if channels is not None and channels != config["channels"]:
        raise OCRModelError(
            f"모델 입력 채널은 {channels}개인데 설정은 {config['channels']}개"
            f"({'흑백' if config['channels'] == 1 else '컬러'})입니다. [인식 설정]의 색상을 확인하세요."
        )
    if height is not None and height != config["height"]:
        raise OCRModelError(
            f"모델 입력 높이는 {height}인데 설정은 {config['height']}입니다. [인식 설정]의 입력 높이를 확인하세요."
        )

    sample = np.full((40, 170, 3), 128, dtype=np.uint8)
    try:
        output = runner(preprocess(sample, config, width))
    except Exception as exc:
        raise OCRModelError(
            f"OCR 모델이 설정한 입력 크기(높이 {config['height']}, 채널 {config['channels']})로 실행되지 않습니다.\n"
            f"[인식 설정]의 입력 크기·색상이 학습 때와 같은지 확인하세요.\n\n(세부 오류) {_short_error(exc)}"
        ) from exc
    scores = _scores_2d(output, _class_counts(config))
    _fit_classes(config, scores)

    label = ENGINE_LABELS[config["engine"]]
    description = f"{label} · {config_summary(config)}"
    if config.get("space_added"):
        description += " + 공백"
    epoch = config["info"].get("epoch")
    if epoch is not None:
        description += f" · epoch {epoch}"
    description += f" · {source}"
    return OCRModel(runner, config, description, source, fixed_width=width)
