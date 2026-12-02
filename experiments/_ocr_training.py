"""Number-plate crops and vocabulary for the 03 and 04 OCR trainings."""

import csv
import unicodedata
from functools import partial

import torch
from PIL import Image
from torch import nn
from torch.utils.data import Dataset
from torchvision.transforms.functional import pil_to_tensor, resize

from _ocr_metrics import append_results, measure_ocr, plot_results, write_summary
from _torch_training import fit, loaders, training_device
from _train_common import new_run


class PlateFeatures(nn.Sequential):
    """Convert a grayscale crop into a left-to-right visual sequence."""

    def __init__(self):
        super().__init__(
            nn.Conv2d(1, 32, 3, padding=1), nn.BatchNorm2d(32), nn.ReLU(), nn.MaxPool2d(2),
            nn.Conv2d(32, 64, 3, padding=1), nn.BatchNorm2d(64), nn.ReLU(), nn.MaxPool2d(2),
            nn.Conv2d(64, 128, 3, padding=1), nn.BatchNorm2d(128), nn.ReLU(),
        )

    def forward(self, images):
        return super().forward(images).mean(dim=2).transpose(1, 2)


def _read_labels(directory):
    manifest = directory / "labels.csv"
    with manifest.open(encoding="utf-8-sig", newline="") as file:
        reader = csv.DictReader(file)
        if not {"image", "text"}.issubset(reader.fieldnames or ()):
            raise ValueError(f"labels.csv에는 image, text 열이 필요합니다. {manifest}")
        labels = []
        for line, row in enumerate(reader, start=2):
            image = (row["image"] or "").strip()
            text = unicodedata.normalize("NFC", (row["text"] or "").strip())
            path = directory / image
            if not image or not text or not path.is_file():
                raise ValueError(f"이미지 경로와 번호판 문자열을 확인하세요. {manifest}, {line}행")
            labels.append((path, text))
        if not labels:
            raise ValueError(f"OCR 학습 샘플이 없습니다. {manifest}")
    return labels


class PlateTextDataset(Dataset):
    def __init__(self, labels, vocabulary, size, mode):
        self.samples = []
        self.size = size
        for path, text in labels:
            unknown = set(text).difference(vocabulary)
            if unknown:
                raise ValueError(f"학습 문자 사전에 없는 문자가 있습니다. {path.name}, {sorted(unknown)}")
            tokens = [vocabulary[character] for character in text]
            if mode == "ctc":
                repeats = sum(a == b for a, b in zip(tokens, tokens[1:]))
                if len(tokens) + repeats > size[1] // 4:
                    raise ValueError(f"CTC 출력 길이보다 긴 라벨입니다. {path.name}")
            else:
                tokens = [1, *tokens, 2]
            self.samples.append((path, torch.tensor(tokens, dtype=torch.long)))

    def __len__(self):
        return len(self.samples)

    def __getitem__(self, index):
        path, tokens = self.samples[index]
        with Image.open(path) as image:
            crop = resize(image.convert("L"), self.size)
        pixels = pil_to_tensor(crop).float().div_(127.5).sub_(1.0)
        return pixels, tokens


def _collate(samples):
    images, tokens = zip(*samples, strict=True)
    return (
        torch.stack(images),
        nn.utils.rnn.pad_sequence(tokens, batch_first=True, padding_value=0),
        torch.tensor([len(row) for row in tokens], dtype=torch.long),
    )


def train_recognizer(data, output, options, model_type, mode):
    train_labels = _read_labels(data / "train")
    validation_labels = _read_labels(data / "val")
    size = options["size"]
    if len(size) != 2 or any(not isinstance(value, int) or value < 4 or value % 4 for value in size):
        raise ValueError("OCR size는 4의 배수인 높이와 너비를 지정하세요.")
    device = training_device(options)
    first_character_id = 1 if mode == "ctc" else 3
    characters = sorted({char for _, text in train_labels for char in text})
    vocabulary = {char: index for index, char in enumerate(characters, start=first_character_id)}
    train_data = PlateTextDataset(train_labels, vocabulary, size, mode)
    val_data = PlateTextDataset(validation_labels, vocabulary, size, mode)
    train, validation = loaders(train_data, val_data, options, _collate)
    max_tokens = max(len(tokens) for dataset in (train_data, val_data) for _, tokens in dataset.samples)
    model = model_type(len(characters) + first_character_id, size[1] // 4, max_tokens)

    def loss_function(recognizer, batch):
        images, tokens, lengths = batch
        return recognizer.loss(images.to(device), tokens.to(device), lengths)

    run = new_run(output)
    results_csv = run / "results.csv"
    evaluate = partial(
        measure_ocr, device=device, mode=mode, characters=characters, first_character_id=first_character_id
    )
    fit(
        model, train, validation, loss_function, evaluate, run, device, options,
        {
            "architecture": mode,
            "characters": characters,
            "first_character_id": first_character_id,
            "input_size": size,
            "max_tokens": max_tokens,
            "metric": "validation_loss",
        },
        epoch_report=partial(append_results, results_csv),
    )
    plot_results(results_csv, run / "results.png")
    write_summary(run)
