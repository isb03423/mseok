"""Validation metrics and training plots for license-plate recognition."""

import csv
from itertools import groupby, takewhile
from os.path import relpath
from pathlib import Path

from rapidfuzz.distance import Levenshtein

from _train_common import new_run


RESULT_COLUMNS = (
    "epoch",
    "time",
    "train/loss",
    "val/loss",
    "metrics/plate_accuracy",
    "metrics/cer",
    "metrics/plate_correct",
    "metrics/val_images",
    "metrics/character_edits",
    "metrics/reference_characters",
    "lr/pg0",
)


def _decode(tokens, symbols, mode):
    if mode == "ctc":
        tokens = (token for token, _ in groupby(tokens))
    else:
        tokens = takewhile(lambda token: token != 2, tokens)
    return "".join(symbols[token] for token in tokens if token in symbols)


def measure_ocr(recognizer, loader, *, device, mode, characters, first_character_id):
    """Measure exact matches and character edits from image-only OCR predictions."""
    symbols = dict(enumerate(characters, start=first_character_id))
    loss_sum = 0.0
    images_seen = plates_correct = edits = reference_characters = 0
    for images, targets, lengths in loader:
        loss, predictions = recognizer.validation_step(images.to(device), targets.to(device), lengths)
        loss_sum += loss.item()
        for predicted, target, length in zip(predictions.tolist(), targets.tolist(), lengths.tolist(), strict=True):
            prediction = _decode(predicted, symbols, mode)
            expected_tokens = target[:length] if mode == "ctc" else target[1:length - 1]
            expected = "".join(symbols[token] for token in expected_tokens)
            images_seen += 1
            plates_correct += prediction == expected
            edits += Levenshtein.distance(expected, prediction)
            reference_characters += len(expected)

    return loss_sum / len(loader), {
        "metrics/plate_accuracy": plates_correct / images_seen,
        "metrics/cer": edits / reference_characters,
        "metrics/plate_correct": plates_correct,
        "metrics/val_images": images_seen,
        "metrics/character_edits": edits,
        "metrics/reference_characters": reference_characters,
    }


def append_results(csv_path, row, *, total_epochs):
    first_epoch = row["epoch"] == 1
    with csv_path.open("x" if first_epoch else "a", encoding="utf-8", newline="") as file:
        writer = csv.DictWriter(file, fieldnames=RESULT_COLUMNS)
        if first_epoch:
            writer.writeheader()
        writer.writerow(row)
    print(
        f"epoch {row['epoch']}/{total_epochs}  train_loss={row['train/loss']:.4f}  "
        f"val_loss={row['val/loss']:.4f}  plate_accuracy={row['metrics/plate_accuracy']:.2%}  "
        f"CER={row['metrics/cer']:.2%}",
        flush=True,
    )


def plot_results(csv_path, png_path):
    from matplotlib.backends.backend_agg import FigureCanvasAgg
    from matplotlib.figure import Figure

    with csv_path.open(encoding="utf-8", newline="") as file:
        rows = list(csv.DictReader(file))

    figure = Figure(figsize=(12.5, 4), layout="constrained")
    FigureCanvasAgg(figure)
    loss_ax, match_ax, cer_ax = figure.subplots(1, 3)

    max_cer = max((float(row["metrics/cer"]) * 100 for row in rows if row["metrics/cer"]), default=0)
    for axis, column, label, scale, color in (
        (loss_ax, "train/loss", "Train", 1, "#0072B2"),
        (loss_ax, "val/loss", "Validation", 1, "#D55E00"),
        (match_ax, "metrics/plate_accuracy", "Exact plate match", 100, "#0072B2"),
        (cer_ax, "metrics/cer", "Character error rate", 100, "#D55E00"),
    ):
        points = [
            (int(row["epoch"]), float(row[column]) * scale)
            for row in rows
            if row[column] not in (None, "")
        ]
        if points:
            epochs, values = zip(*points, strict=True)
            axis.plot(epochs, values, label=label, color=color, marker="o", markersize=4)

    loss_ax.set(title="Loss", ylabel="Loss")
    match_ax.set(title="Exact plate match", ylabel="Percent", ylim=(-2, 102))
    cer_ax.set(title="Character error rate", ylabel="Percent", ylim=(-2, max(100, max_cer) + 2))
    loss_ax.legend()
    for axis in (loss_ax, match_ax, cer_ax):
        axis.set(xlabel="Epoch", xlim=(0.5, int(rows[-1]["epoch"]) + 0.5))
        axis.grid(alpha=0.25)
    figure.savefig(png_path, dpi=160)


def write_summary(run):
    root = Path(__file__).resolve().parents[1]
    run = run.resolve()
    experiments = root / "experiments"
    report_dir = run
    title = run.name
    if run.is_relative_to(experiments):
        relative = run.relative_to(experiments).parts
        if len(relative) >= 4 and relative[1:3] == ("outputs", "train"):
            title = relative[0]
            report_dir = new_run(root / "reports" / title / run.name)

    csv_path = run / "results.csv"
    with csv_path.open(encoding="utf-8", newline="") as file:
        rows = list(csv.DictReader(file))
    best = min(rows, key=lambda row: float(row["val/loss"]))
    final = rows[-1]
    results = [("최종 · 최저 검증 손실", final)] if best == final else [("최저 검증 손실", best), ("최종", final)]
    lines = [
        f"# {title} OCR 학습 결과",
        "",
        "| 구분 | Epoch | 학습 손실 | 검증 손실 | 번호판 완전 일치율 | 문자 오류율 |",
        "| --- | ---: | ---: | ---: | ---: | ---: |",
    ]
    for label, row in results:
        accuracy = row["metrics/plate_accuracy"]
        match = "—" if not accuracy else (
            f"{float(accuracy):.2%} ({row['metrics/plate_correct']}/{row['metrics/val_images']})"
        )
        cer = f"{float(row['metrics/cer']):.2%}" if row["metrics/cer"] else "—"
        lines.append(
            f"| {label} | {row['epoch']} | {float(row['train/loss']):.4f} | "
            f"{float(row['val/loss']):.4f} | {match} | {cer} |"
        )
    if any(not row["metrics/val_images"] for row in rows):
        lines.extend(["", "손실은 콘솔 로그에서 복원했습니다. 인식 지표는 저장된 체크포인트에서 계산한 값입니다."])
    csv_link = Path(relpath(csv_path, report_dir)).as_posix()
    plot_link = Path(relpath(run / "results.png", report_dir)).as_posix()
    lines.extend(["", f"[Epoch별 결과 CSV](<{csv_link}>)", "", f"![검증 지표 그래프](<{plot_link}>)", ""])
    report = report_dir / "summary.md"
    with report.open("x", encoding="utf-8") as file:
        file.write("\n".join(lines))
    return report
