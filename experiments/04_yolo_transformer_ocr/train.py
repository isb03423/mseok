"""Train the transformer-ocr recognizer or the shared YOLO detector."""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _train_common import launch, train_yolo


def train_ocr(data, output, options, experiment):
    from _ocr_training import train_recognizer
    from src.recognizer import TransformerOCR

    train_recognizer(data, output, options, TransformerOCR, "transformer")


if __name__ == "__main__":
    launch(__file__, {"recognizer": train_ocr, "detector": train_yolo}, selector="stage")
