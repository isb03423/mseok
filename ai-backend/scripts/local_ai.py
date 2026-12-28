import os
import re
import sys
import tkinter as tk
from pathlib import Path
from tempfile import NamedTemporaryFile
from threading import Thread
from tkinter import messagebox, ttk

import uvicorn

from app.main import app

ENV_FILE = Path(".env")
FACILITIES = ("1521", "3585")
FACILITY_KEYS = ("CAMERA_FACILITY_ID", "CAMERA_RELAY_FACILITY_ID")


def save_facility(path: Path, value: str) -> None:
    if value not in FACILITIES:
        raise ValueError("시설 ID는 1521 또는 3585만 선택할 수 있습니다.")

    content = path.read_bytes().decode("utf-8")
    for key in FACILITY_KEYS:
        pattern = rf"(?m)^(\ufeff?[ \t]*(?:export[ \t]+)?{key}[ \t]*=[ \t]*)[^#\r\n]*?([ \t]*(?:#[^\r\n]*)?\r?)$"
        content, count = re.subn(pattern, rf"\g<1>{value}\g<2>", content)
        if count:
            break
    else:
        newline = "\r\n" if "\r\n" in content else "\n"
        content += f"{newline}CAMERA_RELAY_FACILITY_ID={value}{newline}"

    with NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        temp.write(content.encode("utf-8"))
    try:
        Path(temp.name).replace(path)
    finally:
        Path(temp.name).unlink(missing_ok=True)


def main(port: str) -> None:
    window = tk.Tk()
    window.title("AI 백엔드 · 시설 설정")
    window.resizable(False, False)
    panel = ttk.Frame(window, padding=20)
    panel.grid()
    facility = os.getenv(FACILITY_KEYS[0], os.getenv(FACILITY_KEYS[1], "1"))
    status = ttk.Label(panel, text="서버 시작 중")
    status.grid(row=0, columnspan=2, pady=(0, 12))
    server = uvicorn.Server(uvicorn.Config(app, host="127.0.0.1", port=int(port), access_log=False))
    worker = Thread(target=server.run, name="local-ai")
    worker.start()

    def switch(value: str) -> None:
        nonlocal facility
        try:
            save_facility(ENV_FILE, value)
        except (OSError, ValueError) as error:
            messagebox.showerror("저장 실패", str(error), parent=window)
            return
        camera = app.state.camera_stream
        if camera is not None:
            camera.facility_id = int(value)
        facility = value
        update_status()

    buttons = {}
    for column, key in enumerate(FACILITIES):
        button = ttk.Button(panel, text=key, command=lambda value=key: switch(value), width=14)
        button.grid(row=1, column=column, padx=4, ipady=6)
        buttons[key] = button

    def update_status() -> None:
        if not worker.is_alive():
            status.configure(text="서버 종료 · 콘솔을 확인하세요")
        elif server.started:
            status.configure(text=f"현재 시설 {facility} · 포트 {port}")
        for key, button in buttons.items():
            active = key == facility
            button.state(["pressed" if active else "!pressed"])
            button.configure(state="disabled" if active or not server.started or not worker.is_alive() else "normal")

    def refresh() -> None:
        update_status()
        window.after(500, refresh)

    refresh()
    try:
        window.mainloop()
    finally:
        server.should_exit = True
        worker.join()


if __name__ == "__main__":
    main(sys.argv[1])
