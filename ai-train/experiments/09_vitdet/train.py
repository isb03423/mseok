"""Train a ViTDet box detector with Detectron2 and the common COCO dataset."""

import sys
from math import ceil
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from _train_common import coco_splits, launch, new_run


def build_model(options):
    from detectron2 import model_zoo
    from detectron2.config import instantiate

    cfg = model_zoo.get_config("common/models/mask_rcnn_vitdet.py")
    cfg.model.backbone.net.embed_dim = options["embed_dim"]
    cfg.model.backbone.net.num_heads = options["attention_heads"]
    cfg.model.backbone.net.img_size = options["imgsz"]
    cfg.model.backbone.square_pad = options["imgsz"]
    cfg.model.roi_heads.num_classes = 1
    for key in ("mask_in_features", "mask_pooler", "mask_head"):
        cfg.model.roi_heads.pop(key)
    return instantiate(cfg.model)


def train(data, output, options, experiment):
    import torch
    from detectron2.checkpoint import DetectionCheckpointer
    from detectron2.data import (
        DatasetMapper, build_detection_test_loader, build_detection_train_loader,
        get_detection_dataset_dicts, transforms,
    )
    from detectron2.data.datasets import register_coco_instances
    from detectron2.engine import AMPTrainer, SimpleTrainer, default_writers, hooks
    from detectron2.evaluation import COCOEvaluator, inference_on_dataset
    from detectron2.utils.logger import setup_logger
    from _torch_training import training_device

    train_split, val_split = coco_splits(data)
    device = training_device(options)
    checkpoint = None
    if options.get("checkpoint"):
        checkpoint = (experiment / options["checkpoint"]).resolve()
        if not checkpoint.is_file():
            raise FileNotFoundError(f"초기 가중치를 찾을 수 없습니다. {checkpoint}")

    train_name = "plates_vitdet_train"
    val_name = "plates_vitdet_val"
    register_coco_instances(train_name, {}, str(train_split.annotations), str(train_split.images))
    register_coco_instances(val_name, {}, str(val_split.annotations), str(val_split.images))

    augmentations = [transforms.ResizeShortestEdge([options["imgsz"]], options["imgsz"], sample_style="choice")]
    train_samples = get_detection_dataset_dicts([train_name], filter_empty=False)
    train_loader = build_detection_train_loader(
        dataset=train_samples,
        mapper=DatasetMapper(is_train=True, image_format="RGB", augmentations=augmentations),
        total_batch_size=options["batch"],
        num_workers=options["workers"],
    )
    val_loader = build_detection_test_loader(
        dataset=get_detection_dataset_dicts([val_name], filter_empty=False),
        mapper=DatasetMapper(is_train=False, image_format="RGB", augmentations=augmentations),
        num_workers=options["workers"],
    )

    model = build_model(options).to(device)
    run = new_run(output)
    setup_logger(output=str(run))
    optimizer = torch.optim.AdamW(model.parameters(), lr=options["lr"], weight_decay=0.1)
    if options.get("amp", True) and device.type == "cuda":
        scaler = torch.amp.GradScaler("cuda", init_scale=128.0)
        trainer = AMPTrainer(model, train_loader, optimizer, grad_scaler=scaler)
    else:
        trainer = SimpleTrainer(model, train_loader, optimizer)
    checkpointer = DetectionCheckpointer(model, str(run), trainer=trainer)
    if checkpoint:
        checkpointer.load(str(checkpoint))
    period = ceil(len(train_samples) / options["batch"])
    max_iter = options["epochs"] * period
    evaluator = COCOEvaluator(val_name, tasks=("bbox",), distributed=False, output_dir=str(run))

    def validate():
        return inference_on_dataset(model, val_loader, evaluator)

    trainer.register_hooks([
        hooks.IterationTimer(),
        hooks.PeriodicCheckpointer(checkpointer, period),
        hooks.EvalHook(period, validate),
        hooks.BestCheckpointer(period, checkpointer, "bbox/AP"),
        hooks.PeriodicWriter(default_writers(str(run), max_iter), period=20),
    ])
    trainer.train(0, max_iter)


if __name__ == "__main__":
    launch(__file__, train)
