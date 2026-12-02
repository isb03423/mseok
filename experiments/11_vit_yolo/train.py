"""Train a ViT backbone and YOLO detection head on the plate dataset."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _train_common import launch, require_yolo_data


def train(data, output, options, experiment):
    require_yolo_data(data)
    from src.detector import ViTYoloTrainer

    trainer_options = {
        key: value for key, value in options.items() if key not in {"data", "output", "backbone", "pretrained"}
    }
    trainer = ViTYoloTrainer(
        backbone=options["backbone"],
        pretrained=options["pretrained"],
        overrides=dict(
            trainer_options,
            model="yolo26n.yaml", task="detect", data=str(data),
            project=str(output.parent), name=output.name,
        ),
    )
    trainer.train()


if __name__ == "__main__":
    launch(__file__, train)
