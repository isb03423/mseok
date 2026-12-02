"""Shared command-line and dataset paths for the training experiments."""

import json
from argparse import ArgumentParser
from dataclasses import dataclass
from itertools import count
from pathlib import Path

import yaml


PLATE_CLASS = "license_plate"


def launch(script, trainers, *, selector=None):
    experiment = Path(script).resolve().parent
    parser = ArgumentParser(description=f"{experiment.name} 학습을 실행합니다.")
    parser.add_argument("--config", type=Path, default=experiment / "configs" / "train.yaml")
    parser.add_argument("--data", type=Path, help="YOLO YAML 파일 또는 데이터셋 폴더")
    parser.add_argument("--output", type=Path, help="학습 결과를 저장할 경로")
    if selector:
        parser.add_argument(f"--{selector}", choices=tuple(trainers), default=next(iter(trainers)))
    args = parser.parse_args()

    try:
        options = yaml.safe_load(args.config.read_text(encoding="utf-8-sig"))
        if not isinstance(options, dict):
            raise ValueError("학습 설정은 YAML 키-값 형식이어야 합니다.")
        trainer = trainers
        if selector:
            choice = getattr(args, selector)
            options = options.get(choice)
            if not isinstance(options, dict):
                raise ValueError(f"학습 설정에 '{choice}' 항목이 필요합니다.")
            trainer = trainers[choice]
        data = args.data.resolve() if args.data else (experiment / options["data"]).resolve()
        output = args.output.resolve() if args.output else (experiment / options["output"]).resolve()
        if not data.exists():
            raise FileNotFoundError(f"데이터셋 경로를 찾을 수 없습니다. {data}")
        trainer(data, output, options, experiment)
    except (OSError, ValueError, KeyError, yaml.YAMLError) as error:
        parser.error(str(error))


def new_run(output):
    for index in count(1):
        candidate = output if index == 1 else output.with_name(f"{output.name}_{index}")
        try:
            candidate.mkdir(parents=True)
        except FileExistsError:
            continue
        return candidate


@dataclass(frozen=True)
class CocoSplit:
    images: Path
    annotations: Path


def coco_splits(root):
    splits = []
    for split in ("train", "val"):
        images = root / "images" / split
        annotations = root / "annotations" / f"{split}.json"
        if not images.is_dir() or not annotations.is_file():
            raise FileNotFoundError(f"COCO 이미지 폴더와 라벨 파일이 필요합니다. {images}, {annotations}")
        data = json.loads(annotations.read_text(encoding="utf-8-sig"))
        if [category["name"] for category in data["categories"]] != [PLATE_CLASS]:
            raise ValueError(f"COCO categories에는 '{PLATE_CLASS}' 클래스 하나가 필요합니다. {annotations}")
        if not data["images"] or not any(not item.get("iscrowd", 0) for item in data["annotations"]):
            raise ValueError(f"이미지와 검출 라벨이 필요합니다. {annotations}")
        splits.append(CocoSplit(images, annotations))
    return tuple(splits)


def require_yolo_data(data):
    if not data.is_file() or data.suffix.lower() not in (".yaml", ".yml"):
        raise ValueError(f"YOLO 데이터셋 YAML 파일이 필요합니다. {data}")


def train_yolo(data, output, options, experiment):
    require_yolo_data(data)
    from ultralytics import YOLO

    model = options["model"]
    model_path = experiment / model
    if Path(model).parent != Path(".") or model_path.is_file():
        model = str(model_path.resolve())
    options = {key: value for key, value in options.items() if key not in {"data", "output", "model"}}
    YOLO(model, task="detect").train(
        data=str(data), project=str(output.parent), name=output.name, **options
    )
