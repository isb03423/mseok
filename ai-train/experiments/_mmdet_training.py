"""Adapt installed MMDetection recipes to license-plate COCO splits."""

from pathlib import Path

from _train_common import PLATE_CLASS, coco_splits, new_run


DETR = "detr/detr_r50_8xb2-150e_coco.py"
DINO = "dino/dino-4scale_r50_8xb2-12e_coco.py"
DYHEAD = "dyhead/atss_r50_fpn_dyhead_1x_coco.py"


def build_config(recipe, data, options, variant):
    import mmdet
    from mmengine.config import Config
    from mmdet.utils import register_all_modules

    train_split, val_split = coco_splits(data)
    recipe_path = Path(mmdet.__file__).parent / ".mim" / "configs" / recipe
    cfg = Config.fromfile(str(recipe_path))
    register_all_modules(init_default_scope=True)

    if variant == "swin":
        is_dino = recipe == DINO
        cfg.model.backbone = dict(
            type="SwinTransformer", embed_dims=96, depths=[2, 2, 6, 2],
            num_heads=[3, 6, 12, 24], window_size=7,
            out_indices=(1, 2, 3) if is_dino else (3,),
            drop_path_rate=0.2, with_cp=options.get("backbone_checkpointing", True),
        )
        cfg.model.neck.in_channels = [192, 384, 768] if is_dino else [768]
    elif variant == "vit":
        from mmdet.registry import MODELS
        from _vit_pyramid import ViTFeaturePyramid

        MODELS.register_module(module=ViTFeaturePyramid, force=True)
        channels = 256
        cfg.model.data_preprocessor.mean = [0.0, 0.0, 0.0]
        cfg.model.data_preprocessor.std = [255.0, 255.0, 255.0]
        cfg.model.data_preprocessor.pad_size_divisor = 128
        cfg.model.backbone = dict(
            type="ViTFeaturePyramid", backbone=options["backbone"], channels=channels,
            levels=5, pretrained=options.get("pretrained", True),
        )
        cfg.model.neck = dict(type="DyHead", in_channels=channels, out_channels=channels, num_blocks=options["blocks"])
    elif not options.get("pretrained", True):
        cfg.model.backbone.init_cfg = None

    cfg.model.bbox_head.num_classes = 1
    if recipe == DINO:
        cfg.model.num_queries = options["num_queries"]
        cfg.model.test_cfg.max_per_img = min(cfg.model.test_cfg.max_per_img, cfg.model.num_queries)

    scale = (options["imgsz"], options["imgsz"])
    resize = dict(type="Resize", scale=scale, keep_ratio=True)
    for split, dataloader, training in (
        (train_split, cfg.train_dataloader, True),
        (val_split, cfg.val_dataloader, False),
    ):
        load = dict(type="LoadImageFromFile")
        load_boxes = dict(type="LoadAnnotations", with_bbox=True)
        steps = [load, load_boxes, resize] if training else [load, resize, load_boxes]
        dataloader.dataset = dict(
            type="CocoDataset",
            data_root="",
            ann_file=str(split.annotations),
            data_prefix=dict(img=str(split.images)),
            metainfo=dict(classes=(PLATE_CLASS,)),
            pipeline=[*steps, dict(type="PackDetInputs")],
            test_mode=not training,
        )
        dataloader.batch_size = options["batch"] if training else 1
        dataloader.num_workers = options["workers"]
        dataloader.persistent_workers = options["workers"] > 0

    cfg.val_evaluator = dict(type="CocoMetric", ann_file=str(val_split.annotations), metric="bbox")
    cfg.test_dataloader = cfg.test_evaluator = cfg.test_cfg = None
    cfg.train_cfg.max_epochs = options["epochs"]
    cfg.train_cfg.val_interval = 1
    if variant == "vit":
        cfg.optim_wrapper.optimizer = dict(type="AdamW", lr=options["lr"], weight_decay=0.0001)
    else:
        cfg.optim_wrapper.optimizer.lr = options["lr"]
    if options.get("amp", True):
        cfg.optim_wrapper.type = "AmpOptimWrapper"
        cfg.optim_wrapper.loss_scale = dict(init_scale=128.0)
    cfg.param_scheduler = [
        dict(type="MultiStepLR", by_epoch=True, milestones=[max(1, options["epochs"] * 4 // 5)], gamma=0.1)
    ]
    cfg.default_hooks.checkpoint.save_best = "coco/bbox_mAP"
    cfg.randomness = dict(seed=options.get("seed", 42))
    return cfg


def train_mmdet(data, output, options, experiment, *, recipe, variant=None):
    import torch
    from mmengine.runner import Runner
    from _torch_training import training_device

    device = training_device(options)
    if device.type != "cuda":
        raise ValueError("이 MMDetection 설정은 CUDA GPU를 사용합니다.")
    torch.cuda.set_device(device.index or 0)
    cfg = build_config(recipe, data, options, variant)
    if checkpoint := options.get("checkpoint"):
        checkpoint = (experiment / checkpoint).resolve()
        if not checkpoint.is_file():
            raise FileNotFoundError(f"초기 가중치를 찾을 수 없습니다. {checkpoint}")
        cfg.load_from = str(checkpoint)
    cfg.work_dir = str(new_run(output))
    Runner.from_cfg(cfg).train()
