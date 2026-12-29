import io
import json
import os
import re
import subprocess
import tkinter as tk
from collections import deque
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Event, Thread
from tkinter import ttk

ROOT = Path(__file__).resolve().parent
ENV_FILE = ROOT / ".env.demo"
LIVESTOCK_ID = "1138"
IDS = ("1", LIVESTOCK_ID)
DEMO_SLOTS = ("A", "B", "C")
PLATES_FILE = Path(os.getenv("LOCALAPPDATA") or Path.home()) / "BIONEX" / "camera-id-plates.json"
PLATE_PATTERN = re.compile(r"(?:[가-힣]{2})?[0-9]{2,3}[가-힣][0-9]{4}")
COMPOSE = [
    "docker",
    "compose",
    "--env-file",
    ".env.demo",
    "-p",
    "bionex-demo",
    "-f",
    "compose.yaml",
    "-f",
    "compose.demo.yaml",
]


def docker(*args: str, stdin: bytes | None = None) -> str:
    result = subprocess.run(
        args,
        check=False,
        cwd=ROOT,
        input=stdin,
        capture_output=True,
        timeout=120,
        creationflags=subprocess.CREATE_NO_WINDOW,
        env={key: value for key, value in os.environ.items() if key != "CAMERA_FACILITY_ID"},
    )
    if result.returncode:
        raise RuntimeError("Docker 실행 상태와 데모 설정을 확인하세요.")
    return result.stdout.decode().strip()


# 같은 디렉터리에서 교체해 AI가 빈 파일이나 일부만 쓴 ID를 읽지 않도록 한다.
FACILITY_SCRIPT = """
import os, sys
from pathlib import Path
from tempfile import NamedTemporaryFile

path = Path(os.environ["CAMERA_FACILITY_FILE"])
if len(sys.argv) == 2:
    with NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        temp.write(str(int(sys.argv[1])).encode())
    os.replace(temp.name, path)
print(int(path.read_text() if path.exists() else os.environ["CAMERA_FACILITY_ID"]))
"""


def facility_id(*args: str) -> str:
    return docker(*COMPOSE, "exec", "-T", "ai-backend", "python", "-c", FACILITY_SCRIPT, *args)


def apply_id(target: str) -> None:
    if target not in IDS:
        raise ValueError("시설 ID를 선택하세요.")
    original = ENV_FILE.read_bytes()
    updated, count = re.subn(
        rb"(?m)^[ \t]*CAMERA_FACILITY_ID[ \t]*=[^\r\n]*",
        f"CAMERA_FACILITY_ID={target}".encode(),
        original,
    )
    if count != 1:
        raise RuntimeError(".env.demo의 CAMERA_FACILITY_ID 항목을 확인하세요.")
    ENV_FILE.write_bytes(updated)
    try:
        actual = facility_id(target)
        if actual != target:
            raise RuntimeError("시설 ID가 다릅니다.")
    except (OSError, RuntimeError, subprocess.TimeoutExpired) as error:
        if ENV_FILE.read_bytes() == updated:
            ENV_FILE.write_bytes(original)
        raise RuntimeError("적용 실패 · AI 서비스 상태를 확인하고 다시 시도하세요.") from error


def normalized_plate(value: str) -> str:
    plate = "".join(value.split())
    if not PLATE_PATTERN.fullmatch(plate):
        raise ValueError("차량번호 형식을 확인하세요.")
    return plate


def load_demo_plates() -> list[str]:
    try:
        plates = json.loads(PLATES_FILE.read_text(encoding="utf-8"))
    except FileNotFoundError:
        return [""] * len(DEMO_SLOTS)
    if (
        not isinstance(plates, list)
        or len(plates) != len(DEMO_SLOTS)
        or not all(isinstance(plate, str) for plate in plates)
    ):
        raise ValueError("저장된 번호판 목록 형식이 올바르지 않습니다.")
    return plates


def save_demo_plates(plates: list[str]) -> None:
    PLATES_FILE.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=PLATES_FILE.parent) as folder:
        path = Path(folder) / PLATES_FILE.name
        path.write_text(json.dumps(plates, ensure_ascii=False) + "\n", encoding="utf-8")
        path.replace(PLATES_FILE)


# 서비스 키는 데모 컨테이너 안에서만 사용하고, 번호판은 표준 입력으로 받는다.
ARRIVAL_SCRIPT = """
import json
import os
import sys
from datetime import datetime, timezone
from uuid import uuid4

from fastapi import HTTPException

from app.field import provider_call

if os.environ.get("BACKEND_BASE_URL") != "http://backend:8080":
    sys.exit(1)

body = json.dumps({
    "facilityId": int(sys.argv[1]),
    "cameraCode": "camera-id-demo",
    "detectedAt": datetime.now(timezone.utc).isoformat(),
    "recognitionResult": "SUCCESS",
    "plateNumber": sys.stdin.buffer.read().decode("utf-8"),
    "detectionConfidence": 1,
    "ocrConfidence": 1,
    "eventKey": f"camera-id-demo-{uuid4()}",
}).encode()

for attempt in range(2):
    try:
        result = provider_call(
            "BACKEND", "/internal/plate-events", "POST", body, service_key=os.environ["FIELD_SERVICE_KEY"]
        )
        print(result["data"]["entryId"])
        break
    except HTTPException as error:
        # 응답을 받지 못했어도 같은 이벤트 키로 재시도한다.
        if error.status_code not in {502, 503} or attempt == 1:
            print(f"HTTP {error.status_code}")
            break
"""


def register_demo_arrival(value: str) -> str:
    plate = normalized_plate(value)
    result = docker(
        *COMPOSE,
        "exec",
        "-T",
        "ai-backend",
        "/app/.venv/bin/python",
        "-c",
        ARRIVAL_SCRIPT,
        LIVESTOCK_ID,
        stdin=plate.encode("utf-8"),
    )
    if not result.isdecimal():
        reason = f" ({result})" if re.fullmatch(r"HTTP [1-5][0-9]{2}", result) else ""
        raise RuntimeError(f"도착 등록을 확인하지 못했습니다{reason}. 도착 차량 목록을 확인하세요.")
    return result


# Docker 내부에서 Vue와 같은 처리 영상 세션을 열고 재생 토큰은 컨테이너 안에서만 사용한다.
STREAM_SCRIPT = """
import json, os, sys
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

base = "http://127.0.0.1:8000"
camera = int(os.environ["CAMERA_ID"])
headers = {"X-Service-Key": os.environ["FIELD_SERVICE_KEY"], "Content-Type": "application/json"}
body = json.dumps({"viewerId": "camera-preview", "protocol": "MJPEG"}).encode()
request = Request(f"{base}/internal/cameras/{camera}/live-sessions", body, headers)
with urlopen(request, timeout=5) as response:
    session = json.load(response)["data"]
if session["annotated"] is not True:
    sys.exit(1)
with urlopen(base + urlsplit(session["playbackUrl"]).path, timeout=8) as stream:
    for line in stream:
        if line.startswith(b"Content-Length:"):
            size = int(line.split(b":")[1])
            if not 0 < size <= 4194304 or stream.readline().strip():
                sys.exit(1)
            frame = stream.read(size)
            if len(frame) != size:
                break
            print(size, flush=True)
            sys.stdout.buffer.write(frame)
            sys.stdout.buffer.flush()
"""


def preview_frames(stop: Event, frames: deque) -> None:
    while not stop.is_set():
        try:
            with subprocess.Popen(
                [*COMPOSE, "exec", "-T", "ai-backend", "python", "-u", "-c", STREAM_SCRIPT],
                cwd=ROOT,
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                creationflags=subprocess.CREATE_NO_WINDOW,
            ) as process:
                try:
                    while not stop.is_set():
                        size = int(process.stdout.readline())
                        if not 0 < size <= 4194304:
                            break
                        jpeg = process.stdout.read(size)
                        if len(jpeg) != size:
                            break
                        frames.append(jpeg)
                finally:
                    process.terminate()
        except (OSError, ValueError):
            pass
        frames.append(None)
        stop.wait(2)


def main() -> None:
    window = tk.Tk()
    window.title("BIONEX · 카메라 시설 ID")
    window.resizable(False, False)
    frame = ttk.Frame(window, padding=20)
    frame.pack()
    status = tk.StringVar()
    ttk.Label(frame, textvariable=status, font=("Malgun Gothic", 11, "bold")).pack()
    ttk.Label(frame, text="다음 차량부터 선택한 시설에 기록됩니다.").pack(pady=10)
    buttons = ttk.Frame(frame)
    buttons.pack()
    arrivals = ttk.LabelFrame(frame, text=f"축산관계시설 시연 도착 · 청계목장 ({LIVESTOCK_ID})", padding=10)
    arrival_status = tk.StringVar()
    popup = None
    active_id = ""

    def preview() -> None:
        nonlocal popup
        if popup and popup.winfo_exists():
            popup.lift()
            popup.focus_set()
            return
        try:
            from PIL import Image, ImageTk
        except ImportError:
            status.set("영상 보기에 Pillow가 필요합니다. python -m pip install Pillow")
            return

        popup = tk.Toplevel(window)
        popup.title("BIONEX · YOLO 탐지 영상")
        popup.geometry("960x540")
        video = tk.Label(popup, bg="black", fg="white", text="영상 연결 중…")
        video.pack(fill="both", expand=True)
        stop = Event()
        frames = deque(maxlen=1)
        popup.bind("<Destroy>", lambda event: stop.set() if event.widget is popup else None)
        popup.bind("<Escape>", lambda event: popup.destroy())

        def refresh() -> None:
            if frames:
                item = frames.pop()
                if item is None:
                    popup.title("BIONEX · YOLO 탐지 영상")
                    video.configure(image="", text="영상을 기다리는 중입니다. 자동으로 다시 연결합니다.")
                    video.photo = None
                else:
                    jpeg = item
                    try:
                        with Image.open(io.BytesIO(jpeg)) as image:
                            image.thumbnail((video.winfo_width(), video.winfo_height()))
                            video.photo = ImageTk.PhotoImage(image)
                        video.configure(image=video.photo)
                        if active_id:
                            popup.title(f"BIONEX · 시설 {active_id} · YOLO 탐지 영상")
                    except OSError:
                        video.configure(image="", text="영상 프레임을 읽을 수 없습니다.")
            video.after(40, refresh)

        Thread(target=preview_frames, args=(stop, frames), daemon=True).start()
        video.after(40, refresh)

    def set_busy(busy: bool) -> None:
        for widget in buttons.winfo_children() + arrivals.winfo_children():
            if isinstance(widget, (ttk.Button, ttk.Entry)):
                widget.configure(state="disabled" if busy else "normal")
        window.protocol("WM_DELETE_WINDOW", (lambda: None) if busy else window.destroy)

    def run(target: str | None = None) -> None:
        status.set("시설 전환 중…" if target else "현재 ID 확인 중…")
        set_busy(True)

        def work() -> None:
            try:
                if target:
                    apply_id(target)
                message = target or facility_id()
            except RuntimeError as error:
                message = str(error)
            except (OSError, subprocess.TimeoutExpired):
                message = "Docker와 .env.demo 파일을 확인하세요."
            window.after(0, finish, message)

        Thread(target=work).start()

    def finish(message: str) -> None:
        nonlocal active_id
        if message.isdecimal():
            active_id = message
            message = f"현재 시설 ID   {active_id}"
        status.set(message)
        set_busy(False)

    def save_plates() -> None:
        plates = []
        for slot, field in zip(DEMO_SLOTS, plate_fields, strict=True):
            value = field.get()
            try:
                plates.append(normalized_plate(value) if value.strip() else "")
            except ValueError as error:
                arrival_status.set(f"차량 {slot} · {error}")
                return
        try:
            save_demo_plates(plates)
        except OSError:
            arrival_status.set("번호판을 저장하지 못했습니다. 로컬 설정 폴더를 확인하세요.")
            return
        for field, plate in zip(plate_fields, plates, strict=True):
            field.set(plate)
        arrival_status.set("번호판을 저장했습니다.")

    def send_arrival(slot: str, value: str) -> None:
        try:
            plate = normalized_plate(value)
        except ValueError as error:
            arrival_status.set(f"차량 {slot} · {error}")
            return
        set_busy(True)
        arrival_status.set(f"차량 {slot} 도착 등록 중…")

        def finish_arrival(message: str) -> None:
            arrival_status.set(message)
            set_busy(False)

        def work() -> None:
            try:
                entry_id = register_demo_arrival(plate)
                message = f"차량 {slot} 도착 등록 완료 · 방문 번호 {entry_id}"
            except RuntimeError as error:
                message = str(error)
            except (OSError, subprocess.TimeoutExpired):
                message = "Docker 연결을 확인하고 도착 차량 목록을 확인하세요."
            window.after(0, finish_arrival, message)

        Thread(target=work).start()

    for facility in IDS:
        ttk.Button(buttons, text=facility, width=16, command=lambda value=facility: run(value)).pack(
            side="left", padx=5, ipady=9
        )
    ttk.Button(frame, text="YOLO 탐지 영상 보기", command=preview).pack(fill="x", pady=(12, 0), ipady=6)
    arrivals.pack(fill="x", pady=(14, 0))
    try:
        saved_plates = load_demo_plates()
    except (OSError, ValueError):
        saved_plates = [""] * len(DEMO_SLOTS)
        arrival_status.set("저장한 번호판을 불러오지 못했습니다.")
    plate_fields = []
    for row, (slot, plate) in enumerate(zip(DEMO_SLOTS, saved_plates, strict=True)):
        field = tk.StringVar(value=plate)
        plate_fields.append(field)
        ttk.Label(arrivals, text=f"차량 {slot}").grid(row=row, column=0, padx=(0, 8))
        ttk.Entry(arrivals, textvariable=field, width=19).grid(row=row, column=1, pady=3, sticky="ew")
        ttk.Button(arrivals, text="도착 등록", command=lambda s=slot, f=field: send_arrival(s, f.get())).grid(
            row=row, column=2, padx=(8, 0), sticky="ew"
        )
    arrivals.columnconfigure(1, weight=1)
    ttk.Button(arrivals, text="번호판 저장", command=save_plates).grid(row=len(DEMO_SLOTS), column=2, pady=(5, 0))
    ttk.Label(arrivals, textvariable=arrival_status, wraplength=350).grid(
        row=len(DEMO_SLOTS) + 1, column=0, columnspan=3, pady=(6, 0), sticky="w"
    )
    window.after(0, run)
    window.mainloop()


if __name__ == "__main__":
    main()
