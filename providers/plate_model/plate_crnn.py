"""번호판 CRNN의 학습 시 모델 구조와 두 줄 번호판 전처리."""

import numpy as np
import torch
from PIL import Image, ImageOps
from torch import nn

HEIGHT, WIDTH, STEPS = 32, 256, 64
PREPROCESS = "gray-rows-v1-32x256"
ROW_PREPROCESS = "gray-single-line-v1-32x256"
COLOR_ROW_PREPROCESS = "rgb-single-line-v1-32x256"


def row_boundary(gray):
    """Locate a likely separator between the two printed lines."""
    w, h = gray.size
    ratio = w / h
    two_rows = ratio <= 2.1
    split = h // 2
    if h >= 10 and 1.25 <= ratio <= 3.1:
        pixels = np.asarray(gray, dtype=np.float32)
        margin = max(1, w // 12)
        if w > 2 * margin:
            pixels = pixels[:, margin:-margin]
        activity = np.abs(np.diff(pixels, axis=1)).mean(axis=1)
        low, high = int(0.38 * h), min(h - 1, int(0.64 * h) + 1)
        valley = low + int(np.argmin(activity[low:high]))
        top = activity[int(0.13 * h) : valley].mean()
        bottom = activity[valley + 1 : int(0.9 * h)].mean()
        has_gap = min(top, bottom) > 6 and activity[valley] < 0.48 * min(top, bottom)
        two_rows = ratio <= 1.7 or has_gap or (ratio <= 2.1 and min(top, bottom) <= 6)
        if has_gap:
            split = valley
    return split if two_rows and h >= 2 else None


def preprocess(image):
    gray = ImageOps.autocontrast(image.convert("L"))
    w, h = gray.size
    split = row_boundary(gray)
    layout = 2 if split is not None else 1
    if layout == 2:
        upper = gray.crop((0, 0, w, split)).resize((w, h - split), Image.Resampling.BILINEAR)
        lower = gray.crop((0, split, w, h))
        gray = Image.new("L", (2 * w, lower.height))
        gray.paste(upper, (0, 0))
        gray.paste(lower, (w, 0))
    scale = min(WIDTH / gray.width, HEIGHT / gray.height)
    size = (max(1, round(gray.width * scale)), max(1, round(gray.height * scale)))
    canvas = Image.new("L", (WIDTH, HEIGHT), 127)
    canvas.paste(gray.resize(size, Image.Resampling.BILINEAR), (0, (HEIGHT - size[1]) // 2))
    normalized = np.asarray(canvas, dtype=np.float32) / 127.5 - 1
    return torch.from_numpy(normalized).unsqueeze(0), layout


class CRNN(nn.Module):
    def __init__(self, classes, channels=1):
        super().__init__()
        layers = []
        for incoming, outgoing, stride in [
            (channels, 32, (2, 2)),
            (32, 64, (2, 2)),
            (64, 128, (2, 1)),
            (128, 128, (2, 1)),
        ]:
            layers += [
                nn.Conv2d(incoming, outgoing, 3, padding=1, bias=False),
                nn.BatchNorm2d(outgoing),
                nn.ReLU(inplace=True),
                nn.MaxPool2d(stride),
            ]
        self.cnn = nn.Sequential(*layers)
        self.sequence = nn.LSTM(256, 128, num_layers=2, bidirectional=True, dropout=0.1)
        self.classifier = nn.Linear(256, classes)

    def forward(self, images):
        features = self.cnn(images)
        sequence = features.permute(3, 0, 1, 2).flatten(2)
        sequence, _ = self.sequence(sequence)
        return self.classifier(sequence).log_softmax(2)


def row_tensor(image):
    import torch

    gray = ImageOps.autocontrast(image.convert("L"))
    factor = min(256 / gray.width, 32 / gray.height)
    size = tuple(max(1, round(n * factor)) for n in gray.size)
    canvas = Image.new("L", (256, 32), 127)
    canvas.paste(gray.resize(size, Image.Resampling.BILINEAR), (0, (32 - size[1]) // 2))
    return torch.from_numpy(np.asarray(canvas, dtype=np.float32) / 127.5 - 1).unsqueeze(0)


def color_row_tensor(image):
    rgb = ImageOps.autocontrast(image.convert("RGB"))
    factor = min(256 / rgb.width, 32 / rgb.height)
    size = tuple(max(1, round(n * factor)) for n in rgb.size)
    canvas = Image.new("RGB", (256, 32), (127, 127, 127))
    canvas.paste(rgb.resize(size, Image.Resampling.BILINEAR), (0, (32 - size[1]) // 2))
    return torch.from_numpy((np.asarray(canvas, dtype=np.float32) / 127.5 - 1).transpose(2, 0, 1).copy())


def line_boundary(image, force=False):
    """Find a low-activity separator supported by text above and below it."""
    w, h = image.size
    if h < 12 or w < 8 or (not force and w / h > 3.1):
        return None
    gray = np.asarray(ImageOps.autocontrast(image.convert("L")), dtype=np.float32)
    margin = max(1, round(w * 0.08))
    # Horizontal gradients emphasize vertical character edges and suppress horizontal frames.
    activity = np.abs(np.diff(gray[:, margin:-margin], axis=1)).mean(axis=1)
    radius = max(1, round(h * 0.025))
    smooth = np.convolve(activity, np.ones(2 * radius + 1) / (2 * radius + 1), mode="same")
    peak_width = max(2, round(0.18 * h))
    candidates = []
    for y in range(round(0.25 * h), round(0.70 * h)):
        above = smooth[max(round(0.07 * h), y - peak_width) : y - radius]
        below = smooth[y + radius + 1 : min(round(0.94 * h), y + peak_width + 1)]
        if not len(above) or not len(below):
            continue
        ink = min(float(np.percentile(above, 80)), float(np.percentile(below, 80)))
        if ink >= 4 and smooth[y] <= (0.80 if force else 0.62) * ink:
            candidates.append((smooth[y] / ink, y))
    return min(candidates)[1] if candidates else None
