"""Train a Swin-T detector under the DETR or DINO recipe."""

import sys
from functools import partial
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _mmdet_training import DETR, DINO, train_mmdet
from _train_common import launch


if __name__ == "__main__":
    launch(
        __file__,
        {
            "dino": partial(train_mmdet, recipe=DINO, variant="swin"),
            "detr": partial(train_mmdet, recipe=DETR, variant="swin"),
        },
        selector="variant",
    )
