"""Compare detection and recognition on generated images without real plate data."""

import argparse
import base64
import json
import os
from io import BytesIO
from statistics import mean
from time import perf_counter
from typing import Any
from urllib.request import Request, urlopen

from PIL import Image, ImageDraw, ImageFont

EXPECTED = "00가0000"


def generated_images(font_path: str) -> list[tuple[str, Image.Image, bool]]:
    blank = Image.new("RGB", (640, 480), (80, 80, 80))
    plate = Image.new("RGB", (450, 100), (245, 245, 241))
    draw = ImageDraw.Draw(plate)
    draw.rounded_rectangle((2, 2, 447, 97), 5, outline=(45, 45, 45), width=3)
    draw.ellipse((15, 45, 21, 51), fill="gray")
    draw.ellipse((429, 45, 435, 51), fill="gray")
    font = ImageFont.truetype(font_path, 72)
    draw.text((225, 46), EXPECTED, font=font, fill=(16, 16, 16), anchor="mm", stroke_width=1)
    images = [("blank", blank, False)]
    for width in (120, 180, 250, 340, 420):
        scene = Image.new("RGB", (640, 480), (95, 100, 105))
        draw = ImageDraw.Draw(scene)
        draw.polygon([(20, 460), (50, 230), (100, 130), (540, 130), (590, 230), (620, 460)], fill=(40, 42, 43))
        draw.rounded_rectangle((92, 145, 548, 450), 40, fill=(180, 181, 178), outline=(45, 45, 45), width=4)
        draw.rounded_rectangle((148, 155, 492, 225), 14, fill=(49, 57, 62))
        draw.rounded_rectangle((105, 250, 210, 293), 10, fill=(150, 19, 16))
        draw.rounded_rectangle((430, 250, 535, 293), 10, fill=(150, 19, 16))
        draw.rounded_rectangle((145, 315, 495, 399), 10, fill=(85, 85, 85))
        draw.line((100, 405, 540, 405), fill="gray", width=5)
        resized = plate.resize((width, round(width / 4.5)), Image.Resampling.LANCZOS)
        scene.paste(resized, ((640 - width) // 2, 345 - round(width / 9)))
        images.append((f"scene-{width}", scene, True))
    return images


def request_image(url: str, key: str, body: bytes) -> tuple[dict[str, Any], float]:
    request = Request(url, data=body, headers={"X-Service-Key": key, "Content-Type": "application/json"})
    started = perf_counter()
    with urlopen(request, timeout=15) as response:
        result = json.load(response)
    return result.get("data", result), (perf_counter() - started) * 1000


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ai-url", default="http://127.0.0.1:8090")
    parser.add_argument("--font", default="C:/Windows/Fonts/malgunbd.ttf")
    args = parser.parse_args()
    key = os.environ["FIELD_SERVICE_KEY"]
    detections = reads = exact = successful = 0
    elapsed = []
    for name, image, has_plate in generated_images(args.font):
        buffer = BytesIO()
        image.save(buffer, format="JPEG")
        body = json.dumps({"image": base64.b64encode(buffer.getvalue()).decode("ascii")}).encode()
        detection, _ = request_image(f"{args.ai_url}/internal/plate-detections", key, body)
        recognition, ms = request_image(f"{args.ai_url}/internal/plate-recognitions", key, body)
        matches = recognition.get("plateNumber") == EXPECTED
        if has_plate:
            detections += bool(detection["boxes"])
            reads += recognition.get("boundingBox") is not None
            exact += matches
            successful += matches and recognition["status"] == "SUCCESS"
        elapsed.append(ms)
        print(f"{name}: boxes={len(detection['boxes'])}, status={recognition['status']}, exact={matches}, ms={ms:.1f}")
    print(f"Detection: {detections}/5, OCR candidates: {reads}/5, exact: {exact}/5, accepted exact: {successful}/5")
    print(f"Mean recognition HTTP time: {mean(elapsed):.1f} ms")


if __name__ == "__main__":
    main()
