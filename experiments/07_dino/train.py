"""Train DINO with a ResNet-50 backbone through MMDetection."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _mmdet_training import DINO, train_mmdet
from _train_common import launch


def train(data, output, options, experiment):
    train_mmdet(data, output, options, experiment, recipe=DINO)


if __name__ == "__main__":
    launch(__file__, train)
