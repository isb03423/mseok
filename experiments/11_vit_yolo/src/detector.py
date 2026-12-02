"""Use a timm ViT backbone with Ultralytics' YOLO detection head and loss."""

from unittest.mock import patch

from ultralytics.models.yolo.detect import DetectionTrainer
from ultralytics.nn import tasks
from ultralytics.nn.tasks import DetectionModel

from _vit_pyramid import ViTFeaturePyramid


def build_model(backbone, pretrained, classes, verbose=True):
    channels = 192
    model_config = {
        "nc": classes,
        "end2end": True,
        "reg_max": 1,
        "backbone": [[-1, 1, "ViTFeaturePyramid", [backbone, channels, 3, pretrained]]],
        "head": [
            [0, 1, "Index", [channels, 0]],
            [0, 1, "Index", [channels, 1]],
            [0, 1, "Index", [channels, 2]],
            [[1, 2, 3], 1, "Detect", ["nc"]],
        ],
    }
    with patch.object(tasks, "ViTFeaturePyramid", ViTFeaturePyramid, create=True):
        return DetectionModel(model_config, nc=classes, verbose=verbose)


class ViTYoloTrainer(DetectionTrainer):
    def __init__(self, *, backbone, pretrained, overrides):
        self.backbone = backbone
        self.backbone_pretrained = pretrained
        super().__init__(overrides=overrides)

    def get_model(self, cfg=None, weights=None, verbose=True):
        model = build_model(self.backbone, self.backbone_pretrained, self.data["nc"], verbose)
        if weights is not None:
            model.load(weights)
        return model
