"""Train TorchVision and Transformers detectors on the common COCO splits."""

from functools import partial

import torch
from torchvision.datasets import CocoDetection
from torchvision.transforms.functional import pil_to_tensor

from _torch_training import fit, loaders, training_device, validation_loss
from _train_common import PLATE_CLASS, coco_splits, new_run


class PlateCocoDataset(CocoDetection):
    def __init__(self, split, *, label_id):
        super().__init__(str(split.images), str(split.annotations))
        self.label_id = label_id

    def __getitem__(self, index):
        image, raw_annotations = super().__getitem__(index)
        annotations = []
        for item in raw_annotations:
            if item.get("iscrowd", 0):
                continue
            x, y, width, height = item["bbox"]
            x1, y1 = max(x, 0), max(y, 0)
            x2, y2 = min(x + width, image.width), min(y + height, image.height)
            if x2 <= x1 or y2 <= y1:
                continue
            annotations.append(
                {
                    "bbox": [x1, y1, x2 - x1, y2 - y1],
                    "category_id": self.label_id,
                    "iscrowd": 0,
                    "area": (x2 - x1) * (y2 - y1),
                }
            )
        return image, {"image_id": self.ids[index], "annotations": annotations}


def _ssdlite_collate(samples):
    images, targets = [], []
    for image, target in samples:
        boxes = [
            [x, y, x + width, y + height]
            for x, y, width, height in (item["bbox"] for item in target["annotations"])
        ]
        images.append(pil_to_tensor(image).float().div_(255))
        targets.append(
            {
                "image_id": torch.tensor(target["image_id"], dtype=torch.int64),
                "boxes": torch.tensor(boxes, dtype=torch.float32).reshape(-1, 4),
                "labels": torch.ones(len(boxes), dtype=torch.int64),
            }
        )
    return images, targets


def _ssdlite_val_score(model, loader, device):
    from pycocotools.cocoeval import COCOeval

    coco = loader.dataset.coco
    category_id = coco.getCatIds()[0]
    detections = []
    for images, targets in loader:
        predictions = model([image.to(device) for image in images])
        for target, prediction in zip(targets, predictions, strict=True):
            boxes = prediction["boxes"].cpu().tolist()
            scores = prediction["scores"].cpu().tolist()
            for (x1, y1, x2, y2), score in zip(boxes, scores, strict=True):
                detections.append(
                    {
                        "image_id": target["image_id"].item(),
                        "category_id": category_id,
                        "bbox": [x1, y1, x2 - x1, y2 - y1],
                        "score": score,
                    }
                )
    if not detections:
        return 1.0

    evaluator = COCOeval(coco, coco.loadRes(detections), "bbox")
    evaluator.evaluate()
    evaluator.accumulate()
    evaluator.summarize()
    return 1.0 - float(evaluator.stats[0])


def train_ssdlite(data, output, options, experiment):
    from torchvision.models import MobileNet_V3_Large_Weights
    from torchvision.models.detection import ssdlite320_mobilenet_v3_large

    train_split, val_split = coco_splits(data)
    device = training_device(options)
    train, validation = loaders(
        PlateCocoDataset(train_split, label_id=1),
        PlateCocoDataset(val_split, label_id=1),
        options,
        _ssdlite_collate,
    )
    weights = MobileNet_V3_Large_Weights.DEFAULT if options.get("pretrained", True) else None
    model = ssdlite320_mobilenet_v3_large(weights=None, weights_backbone=weights, num_classes=2)

    def loss_function(detector, batch):
        images, targets = batch
        losses = detector(
            [image.to(device) for image in images],
            [{key: value.to(device) for key, value in target.items()} for target in targets],
        )
        return sum(losses.values())

    fit(
        model, train, validation, loss_function,
        partial(_ssdlite_val_score, device=device), new_run(output), device, options,
        {"architecture": "ssdlite320_mobilenet_v3_large", "classes": [PLATE_CLASS], "metric": "1-coco_mAP"},
        freeze_bn=True,
    )


def _transformers_collate(samples, *, processor, size, model_type):
    images, targets = zip(*samples, strict=True)
    batch = processor(
        images=list(images),
        annotations=list(targets),
        size={"height": size, "width": size},
        return_tensors="pt",
    )
    if model_type == "yolos":
        batch.pop("pixel_mask", None)
    return batch


def train_transformers(data, output, options, experiment):
    from transformers import AutoImageProcessor, AutoModelForObjectDetection

    train_split, val_split = coco_splits(data)
    device = training_device(options)
    model_ref = options["model"]
    local_model = experiment / model_ref
    if local_model.exists():
        model_ref = str(local_model.resolve())
    processor = AutoImageProcessor.from_pretrained(model_ref)
    model = AutoModelForObjectDetection.from_pretrained(
        model_ref,
        id2label={0: PLATE_CLASS},
        label2id={PLATE_CLASS: 0},
        ignore_mismatched_sizes=True,
        use_kernels=False,
    )
    collate = partial(
        _transformers_collate, processor=processor, size=options["imgsz"], model_type=model.config.model_type
    )
    train, validation = loaders(
        PlateCocoDataset(train_split, label_id=0),
        PlateCocoDataset(val_split, label_id=0),
        options,
        collate,
    )
    run = new_run(output)
    processor.save_pretrained(run)
    model.config.save_pretrained(run)

    def loss_function(detector, batch):
        batch = batch.to(device)
        batch["labels"] = [{key: value.to(device) for key, value in label.items()} for label in batch["labels"]]
        return detector(**batch).loss

    fit(
        model, train, validation, loss_function,
        partial(validation_loss, loss_function=loss_function), run, device, options,
        {"architecture": model.config.model_type, "classes": [PLATE_CLASS], "imgsz": options["imgsz"],
         "metric": "validation_loss"},
    )
