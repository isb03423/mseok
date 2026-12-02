"""Run Deformable DETR training for this experiment."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _train_common import launch


def train(data, output, options, experiment):
    from _coco_training import train_transformers

    train_transformers(data, output, options, experiment)


if __name__ == "__main__":
    launch(__file__, train)
