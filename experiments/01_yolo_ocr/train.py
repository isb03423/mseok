"""Train the license-plate detector for experiment 01."""

from argparse import ArgumentParser
from pathlib import Path

import yaml


EXPERIMENT_DIR = Path(__file__).resolve().parent
DEFAULT_CONFIG = EXPERIMENT_DIR / "configs" / "train.yaml"


def main() -> None:
    parser = ArgumentParser(description="차량 번호판 검출 모델을 학습합니다.")
    parser.add_argument(
        "--config",
        type=Path,
        default=DEFAULT_CONFIG,
        help="학습 설정 YAML 경로 (기본값: configs/train.yaml)",
    )
    parser.add_argument("--data", type=Path, help="검출 데이터셋 YAML 경로를 덮어씁니다.")
    args = parser.parse_args()

    try:
        options = yaml.safe_load(args.config.read_text(encoding="utf-8-sig"))
    except (OSError, yaml.YAMLError) as error:
        parser.error(f"학습 설정을 읽을 수 없습니다 ({args.config}): {error}")

    if not isinstance(options, dict):
        parser.error(f"학습 설정은 YAML 키-값 형식이어야 합니다 ({args.config}).")

    model = options.pop("model", None)
    data = options.pop("data", None)
    project = options.pop("project", "outputs/train")
    if not isinstance(model, str) or not model.strip():
        parser.error(f"학습 설정에 model을 지정하세요 ({args.config}).")
    if not isinstance(project, str) or not project.strip():
        parser.error(f"학습 설정에 유효한 project 경로를 지정하세요 ({args.config}).")

    if args.data is not None:
        data_path = args.data.resolve()
    elif isinstance(data, str) and data.strip():
        data_path = (EXPERIMENT_DIR / data).resolve()
    else:
        parser.error(f"학습 설정에 data를 지정하거나 --data를 사용하세요 ({args.config}).")

    if not data_path.is_file():
        parser.error(f"검출 데이터셋 YAML 파일을 찾을 수 없습니다: {data_path}")

    model_path = EXPERIMENT_DIR / model
    if Path(model).parent != Path(".") or model_path.is_file():
        model = str(model_path.resolve())

    from ultralytics import YOLO

    detector = YOLO(model, task="detect")
    detector.train(
        data=str(data_path),
        project=str((EXPERIMENT_DIR / project).resolve()),
        **options,
    )


if __name__ == "__main__":
    main()
