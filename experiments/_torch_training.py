"""Training loop shared by the native PyTorch detection and OCR models."""

from math import isfinite
from time import perf_counter

import torch
from torch import nn
from torch.utils.data import DataLoader


def training_device(options):
    device = torch.device(options.get("device", "cuda:0"))
    if device.type == "cuda" and not torch.cuda.is_available():
        raise ValueError(f"CUDA를 사용할 수 없습니다. device={device}")
    torch.manual_seed(options.get("seed", 42))
    return device


def loaders(train, validation, options, collate):
    settings = {
        "batch_size": options["batch"],
        "num_workers": options["workers"],
        "pin_memory": str(options.get("device", "cuda:0")).startswith("cuda"),
        "collate_fn": collate,
    }
    return DataLoader(train, shuffle=True, **settings), DataLoader(validation, **settings)


def validation_loss(model, loader, loss_function):
    return sum(loss_function(model, batch).item() for batch in loader) / len(loader)


def _save_checkpoint(path, checkpoint):
    temporary = path.with_suffix(".tmp")
    torch.save(checkpoint, temporary)
    temporary.replace(path)


def fit(
    model, train, validation, loss_function, validate, output, device, options, metadata, *,
    freeze_bn=False, epoch_report=None,
):
    model.to(device)
    optimizer = torch.optim.AdamW(
        (parameter for parameter in model.parameters() if parameter.requires_grad),
        lr=options["lr"],
        weight_decay=options.get("weight_decay", 0.0001),
    )
    amp = bool(options.get("amp", True)) and device.type == "cuda"
    scaler = torch.amp.GradScaler("cuda", init_scale=128.0, enabled=amp)
    best = float("inf")
    start_time = perf_counter()

    for epoch in range(1, options["epochs"] + 1):
        model.train()
        if freeze_bn:
            for module in model.modules():
                if isinstance(module, nn.BatchNorm2d):
                    module.eval()
        total = 0.0
        for batch in train:
            optimizer.zero_grad(set_to_none=True)
            with torch.autocast(device_type=device.type, enabled=amp):
                loss = loss_function(model, batch)
            loss_value = loss.detach().item()
            if not isfinite(loss_value):
                raise RuntimeError(f"Loss became non-finite at epoch {epoch}: {loss_value}")
            scaler.scale(loss).backward()
            scaler.step(optimizer)
            scaler.update()
            total += loss_value

        model.eval()
        with torch.inference_mode():
            result = validate(model, validation)
        score, metrics = result if isinstance(result, tuple) else (result, {})
        if not isfinite(score):
            raise RuntimeError(f"Validation score became non-finite at epoch {epoch}: {score}")
        train_loss = total / len(train)
        checkpoint = {
            **metadata,
            "epoch": epoch,
            "model_state": model.state_dict(),
            "optimizer_state": optimizer.state_dict(),
            "train_loss": train_loss,
            "validation_score": score,
        }
        if metrics:
            checkpoint["validation_metrics"] = metrics
        _save_checkpoint(output / "last.pt", checkpoint)
        if score < best:
            _save_checkpoint(output / "best.pt", checkpoint)
            best = score
        if epoch_report is None:
            print(f"epoch {epoch}/{options['epochs']}  train_loss={train_loss:.4f}  val_score={score:.4f}", flush=True)
        else:
            epoch_report(
                {
                    "epoch": epoch,
                    "time": perf_counter() - start_time,
                    "train/loss": train_loss,
                    "val/loss": score,
                    **metrics,
                    "lr/pg0": optimizer.param_groups[0]["lr"],
                },
                total_epochs=options["epochs"],
            )
