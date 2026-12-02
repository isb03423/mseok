"""Extract a repeatable train/val subset from the two license-plate OCR ZIPs.

Only the selected source images are copied. Each split has images/ and a
labels.csv with the image,text columns expected by experiments 03 and 04.
"""

import argparse
import csv
import json
import random
import shutil
import tempfile
import unicodedata
from collections import defaultdict
from dataclasses import dataclass
from fractions import Fraction
from math import floor
from pathlib import Path, PurePosixPath
from zipfile import BadZipFile, ZipFile, ZipInfo


ROOT = Path(__file__).resolve().parent
DEFAULT_SOURCE = ROOT.parent / "테스트 데이터셋"
IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".bmp", ".webp", ".tif", ".tiff"}
SPLITS = ("train", "val")


@dataclass(frozen=True)
class Sample:
    image: ZipInfo
    text: str


def _member_path(value):
    return PurePosixPath(value.replace("\\", "/"))


def _read_pairs(image_zip, label_zip):
    images = {}
    for member in image_zip.infolist():
        path = _member_path(member.filename)
        if member.is_dir() or path.suffix.lower() not in IMAGE_EXTENSIONS:
            continue
        stem = path.stem.casefold()
        if stem in images:
            raise ValueError(f"같은 이미지 이름이 ZIP에 두 번 있습니다. {path.name}")
        images[stem] = member

    pairs = {}
    unmatched_labels = 0
    for member in label_zip.infolist():
        path = _member_path(member.filename)
        if member.is_dir() or path.suffix.lower() != ".json":
            continue
        try:
            document = json.loads(label_zip.read(member))
        except (ValueError, UnicodeError) as error:
            raise ValueError(f"라벨 JSON을 읽을 수 없습니다. {path.name}, {error}") from error
        if (
            not isinstance(document, dict)
            or not isinstance(document.get("imagePath"), str)
            or not document["imagePath"].strip()
            or not isinstance(document.get("value"), str)
            or not document["value"].strip()
        ):
            raise ValueError(f"imagePath와 value가 모두 필요합니다. {path.name}")

        image_key = _member_path(document["imagePath"]).stem.casefold()
        image = images.get(image_key)
        if image is None:
            unmatched_labels += 1
            continue
        if image_key in pairs:
            raise ValueError(f"한 이미지에 라벨 JSON이 두 개 이상 있습니다. {path.name}")
        pairs[image_key] = Sample(image, unicodedata.normalize("NFC", document["value"].strip()))

    samples = [pairs[key] for key in sorted(pairs)]
    return samples, len(images) - len(samples), unmatched_labels


def _cover_alphabet(groups, order, slots, capacity):
    """Reserve one training image from each group needed to cover all characters."""
    by_character = defaultdict(list)
    for number in order:
        for character in set(number):
            by_character[character].append(number)

    chosen, seen = [], set()
    for character in sorted(by_character, key=lambda item: (len(by_character[item]), item)):
        if character in seen:
            continue
        if len(chosen) == slots:
            return []
        number = min(by_character[character], key=lambda item: len(groups[item]))
        group_size = len(groups[number])
        if group_size > capacity:
            return []
        chosen.append(number)
        seen.update(number)
        capacity -= group_size
    return chosen


def _split_samples(samples, count, ratio, seed):
    if count < 2:
        raise ValueError("train과 val에 각각 1장 이상 들어가도록 --count를 2 이상 지정하세요.")
    if count > len(samples):
        raise ValueError(f"요청은 {count:,}장이지만 이미지와 라벨이 매칭된 샘플은 {len(samples):,}장입니다.")

    train_count = max(1, min(count - 1, floor(count * ratio + Fraction(1, 2))))
    val_count = count - train_count
    train_capacity = len(samples) - val_count

    groups = defaultdict(list)
    for sample in samples:
        groups[sample.text].append(sample)
    if len(groups) < 2:
        raise ValueError("번호판 정답을 서로 다른 split에 배정하려면 서로 다른 번호판이 2개 이상 필요합니다.")

    rng = random.Random(seed)
    order = sorted(groups)
    for _ in range(24):
        rng.shuffle(order)
        reserve = _cover_alphabet(groups, order, train_count, train_capacity)
        training_groups = set(reserve)
        group_size = sum(len(groups[number]) for number in reserve)
        for number in order:
            if group_size >= train_count:
                break
            if number not in training_groups and group_size + len(groups[number]) <= train_capacity:
                training_groups.add(number)
                group_size += len(groups[number])
        if group_size < train_count:
            continue

        remaining = [sample for number in order if number in training_groups for sample in groups[number]]
        train = [rng.choice(groups[number]) for number in reserve]
        selected = {sample.image.filename for sample in train}
        train.extend(rng.sample(
            [sample for sample in remaining if sample.image.filename not in selected],
            train_count - len(train),
        ))
        train_characters = {character for sample in train for character in sample.text}
        val_pool = [
            sample
            for number in order
            if number not in training_groups and set(number).issubset(train_characters)
            for sample in groups[number]
        ]
        if len(val_pool) >= val_count:
            rng.shuffle(train)
            return {"train": train, "val": rng.sample(val_pool, val_count)}

    raise ValueError("이 개수와 비율에서는 번호판 중복과 미학습 문자를 피하는 분할을 찾지 못했습니다.")


def _check_destination(output):
    if output.exists() and not output.is_dir():
        raise ValueError(f"결과 경로가 폴더가 아닙니다. {output}")
    for name in SPLITS:
        split = output / name
        if split.is_symlink() or (split.exists() and (not split.is_dir() or any(split.iterdir()))):
            raise ValueError(f"결과 폴더를 덮어쓸 수 없습니다. 비어 있는 폴더 또는 --output을 사용하세요. {split}")


def _write_split(image_zip, samples, target):
    images = target / "images"
    images.mkdir(parents=True)
    with (target / "labels.csv").open("w", encoding="utf-8-sig", newline="") as manifest:
        writer = csv.writer(manifest)
        writer.writerow(("image", "text"))
        for index, sample in enumerate(samples, start=1):
            extension = _member_path(sample.image.filename).suffix.lower()
            name = f"{index:06d}{extension}"
            with image_zip.open(sample.image) as source, (images / name).open("wb") as destination:
                shutil.copyfileobj(source, destination)
            writer.writerow((f"images/{name}", sample.text))


def _publish(staged, output):
    _check_destination(output)
    output.mkdir(parents=True, exist_ok=True)
    removed, moved = [], []
    try:
        for name in SPLITS:
            target = output / name
            if target.exists():
                target.rmdir()
                removed.append(target)
            (staged / name).rename(target)
            moved.append(name)
    except BaseException:
        for name in reversed(moved):
            (output / name).rename(staged / name)
        for target in removed:
            target.mkdir(exist_ok=True)
        raise


def _parse_ratio(value):
    try:
        ratio = Fraction(value)
    except (ValueError, ZeroDivisionError) as error:
        raise argparse.ArgumentTypeError("0.8 또는 4/5처럼 비율을 지정하세요.") from error
    if not 0 < ratio < 1:
        raise argparse.ArgumentTypeError("학습 비율은 0보다 크고 1보다 작아야 합니다.")
    return ratio


def main():
    parser = argparse.ArgumentParser(description="번호판 OCR ZIP에서 지정한 수만큼 train/val 데이터셋을 준비합니다.")
    parser.add_argument("--images-zip", type=Path, default=DEFAULT_SOURCE / "[원천]자동차번호판OCR데이터.zip")
    parser.add_argument("--labels-zip", type=Path, default=DEFAULT_SOURCE / "[라벨]자동차번호판OCR_train.zip")
    parser.add_argument("--output", type=Path, default=ROOT / "datasets" / "recognition")
    parser.add_argument("--count", required=True, type=int, help="학습과 검증을 합한 이미지 수")
    parser.add_argument("--train-ratio", type=_parse_ratio, default=Fraction(4, 5), help="학습 비율 (기본 0.8)")
    parser.add_argument("--seed", type=int, default=42, help="같은 분할을 재현하기 위한 시드 (기본 42)")
    parser.add_argument("--dry-run", action="store_true", help="분할 개수만 계산하고 디스크에 저장하지 않습니다.")
    args = parser.parse_args()

    try:
        output = args.output.resolve()
        if not args.dry_run:
            _check_destination(output)
        with ZipFile(args.images_zip) as image_zip, ZipFile(args.labels_zip) as label_zip:
            samples, image_only, label_only = _read_pairs(image_zip, label_zip)
            splits = _split_samples(samples, args.count, args.train_ratio, args.seed)
            print(f"매칭 {len(samples):,}쌍 | 이미지 단독 {image_only:,}장 | 라벨 단독 {label_only:,}개")
            print(f"train {len(splits['train']):,}장 | val {len(splits['val']):,}장 | seed {args.seed}")
            if args.dry_run:
                return

            output.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(prefix=".prepare-ocr-", dir=output.parent) as directory:
                staged = Path(directory)
                for name, cases in splits.items():
                    _write_split(image_zip, cases, staged / name)
                _publish(staged, output)
        print(f"OCR 데이터셋을 저장했습니다. {output}")
    except (OSError, RuntimeError, ValueError, BadZipFile) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
