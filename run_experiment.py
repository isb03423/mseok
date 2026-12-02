"""Prepare the experiment's CUDA environment and optionally run an entry point."""

import argparse
import ctypes
import os
import platform
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


ROOT = Path(__file__).resolve().parent
WINDOWS = sys.platform == "win32"
WSL_EXPERIMENTS = {"07", "08", "09", "12"}
DETECTRON2_COMMIT = "247691a1c292654867deb35cabb27f18d75a1363"

# Driver API thresholds used for selection and the published x64 wheel architectures.
CUDA_WHEELS = {
    "13.2": (13020, {7: 5, 8: 0, 9: 0, 10: 0, 12: 0}),
    "13.0": (13000, {7: 5, 8: 0, 9: 0, 10: 0, 12: 0}),
    "12.6": (12060, {5: 0, 6: 0, 7: 0, 8: 0, 9: 0}),
}

TORCH_PROBE = """
import sys
import torch
from torchvision.ops import nms

if torch.version.cuda != sys.argv[1]:
    raise RuntimeError(f'CUDA {sys.argv[1]} 필요, 설치된 PyTorch CUDA: {torch.version.cuda}')
device = 'cuda:0'
x = torch.ones((2, 2), device=device)
if (x @ x).sum().item() != 8:
    raise RuntimeError('PyTorch CUDA 행렬 곱 검증 실패')
boxes = torch.tensor([[0., 0., 1., 1.]], device=device)
if nms(boxes, torch.ones(1, device=device), 0.5).item() != 0:
    raise RuntimeError('TorchVision CUDA NMS 검증 실패')
"""

MMCV_PROBE = """
import torch
from importlib.metadata import version
from mmdet import __version__
from mmcv.ops import ModulatedDeformConv2d
from mmcv.ops.multi_scale_deform_attn import MultiScaleDeformableAttnFunction

if version('mmcv') != '2.1.0':
    raise RuntimeError('MMCV 2.1.0이 필요합니다.')
device = 'cuda:0'
conv = ModulatedDeformConv2d(1, 1, 3).to(device)
conv(torch.ones(1, 1, 4, 4, device=device), torch.zeros(1, 18, 2, 2, device=device),
     torch.ones(1, 9, 2, 2, device=device))
MultiScaleDeformableAttnFunction.apply(
    torch.ones(1, 1, 1, 1, device=device), torch.tensor([[1, 1]], device=device),
    torch.tensor([0], device=device), torch.full((1, 1, 1, 1, 1, 2), 0.5, device=device),
    torch.ones(1, 1, 1, 1, 1, device=device), 64,
)
torch.cuda.synchronize()
"""

DETECTRON2_PROBE = """
import json
import sys
import torch
from importlib.metadata import distribution
from detectron2.layers import ROIAlignRotated

direct_url = distribution('detectron2').read_text('direct_url.json') or '{}'
if json.loads(direct_url).get('vcs_info', {}).get('commit_id') != sys.argv[2]:
    raise RuntimeError('프로젝트에 지정된 Detectron2 커밋이 필요합니다.')
device = 'cuda:0'
rois = torch.tensor([[0., 1., 1., 1., 1., 0.]], device=device)
ROIAlignRotated((2, 2), 1.0, 1)(torch.ones(1, 1, 3, 3, device=device), rois)
torch.cuda.synchronize()
"""


def detect_gpu():
    try:
        cuda = ctypes.WinDLL("nvcuda.dll") if WINDOWS else ctypes.CDLL("libcuda.so.1")
    except OSError as exc:
        raise RuntimeError("NVIDIA CUDA 드라이버를 찾을 수 없습니다. NVIDIA GPU와 드라이버가 필요합니다.") from exc

    driver = ctypes.c_int()
    device = ctypes.c_int()
    major, minor = ctypes.c_int(), ctypes.c_int()
    name = ctypes.create_string_buffer(256)
    for call, args in (
        (cuda.cuInit, (0,)),
        (cuda.cuDriverGetVersion, (ctypes.byref(driver),)),
        (cuda.cuDeviceGet, (ctypes.byref(device), 0)),
        (cuda.cuDeviceComputeCapability, (ctypes.byref(major), ctypes.byref(minor), device)),
        (cuda.cuDeviceGetName, (name, len(name), device)),
    ):
        status = call(*args)
        if status:
            raise RuntimeError(f"CUDA GPU 감지 실패 ({call.__name__}, 오류 {status}). GPU와 드라이버를 확인하세요.")
    return name.value.decode(errors="replace"), driver.value, (major.value, minor.value)


def compatible_cuda(driver, capability):
    major, minor = capability
    versions = []
    for version, (minimum_driver, architectures) in CUDA_WHEELS.items():
        if driver >= minimum_driver and major in architectures and minor >= architectures[major]:
            versions.append(version)
    if not versions:
        raise RuntimeError(f"GPU 아키텍처 {major}.{minor}, CUDA 드라이버 API {driver}에 맞는 휠이 없습니다.")
    return versions


def find_toolkits(versions):
    cuda_home = os.environ.get("CUDA_HOME")
    nvcc_on_path = shutil.which("nvcc")
    candidates = [Path(f"/usr/local/cuda-{version}/bin/nvcc") for version in versions]
    candidates.append(Path("/usr/local/cuda/bin/nvcc"))
    if nvcc_on_path:
        candidates.insert(0, Path(nvcc_on_path))
    if cuda_home:
        candidates.insert(0, Path(cuda_home) / "bin/nvcc")

    toolkits = {}
    for nvcc in dict.fromkeys(candidates):
        if nvcc.is_file():
            result = subprocess.run([nvcc, "--version"], capture_output=True, text=True)
            version = re.search(r"release (\d+\.\d+)", result.stdout)
            if result.returncode == 0 and version:
                toolkits.setdefault(version[1], nvcc.parent.parent)
    return toolkits


def install_requirements(pip, requirements, cuda_version):
    if cuda_version == "13.2":
        subprocess.run([*pip, "install", "-r", requirements], check=True)
        return

    text = requirements.read_text(encoding="utf-8")
    if WINDOWS:
        # PyTorch 2.15 dropped its cu126 and cu130 wheels.
        text = text.replace("torch==2.15.0+", "torch==2.14.0+")
        text = text.replace("torchvision==0.29.1+", "torchvision==0.29.0+")
    text = text.replace("cu132", f"cu{cuda_version.replace('.', '')}")
    with tempfile.TemporaryDirectory() as temp:
        resolved = Path(temp) / "requirements.txt"
        resolved.write_text(text, encoding="utf-8")
        subprocess.run([*pip, "install", "-r", resolved], check=True)


def ensure_extension(python, pip, experiment, toolkit, cuda_version, capability):
    detectron = experiment == "09"
    if detectron:
        probe = [python, "-c", TORCH_PROBE + DETECTRON2_PROBE, cuda_version, DETECTRON2_COMMIT]
        pin = "detectron2==0.6"
        source = f"git+https://github.com/facebookresearch/detectron2.git@{DETECTRON2_COMMIT}"
    else:
        probe = [python, "-c", TORCH_PROBE + MMCV_PROBE, cuda_version]
        source = pin = "mmcv==2.1.0"

    result = subprocess.run(probe, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if result.returncode == 0:
        return
    subprocess.run([python, "-c", TORCH_PROBE, cuda_version], check=True)
    if not toolkit:
        raise RuntimeError(f"{pin} CUDA 검증 실패. WSL2에 CUDA Toolkit {cuda_version} (nvcc)을 설치하거나 "
                           f"CUDA_HOME을 설정하세요.\n{result.stderr.strip()}")
    if not shutil.which(os.environ.get("CXX", "c++")):
        raise RuntimeError("WSL2에서 C++ 컴파일러를 찾을 수 없습니다. build-essential을 설치하거나 CXX를 설정하세요.")
    if detectron and not shutil.which("git"):
        raise RuntimeError("Detectron2 소스 설치에는 WSL2의 Git이 필요합니다.")

    major, minor = capability
    env = dict(os.environ, CUDA_HOME=str(toolkit), FORCE_CUDA="1", MMCV_WITH_OPS="1",
               TORCH_CUDA_ARCH_LIST=f"{major}.{minor}")
    env["PATH"] = os.pathsep.join([str(python.parent), str(toolkit / "bin"), env.get("PATH", "")])
    target_headers = toolkit / "targets/x86_64-linux/include"
    if (target_headers / "cuda_runtime_api.h").is_file() and not (toolkit / "include/cuda_runtime_api.h").is_file():
        include_paths = [str(target_headers), str(target_headers / "cccl"), env.get("CPATH", "")]
        env["CPATH"] = os.pathsep.join(filter(None, include_paths))
    env.setdefault("MAX_JOBS", "2")
    print(f"{pin} CUDA 확장 빌드 (CUDA {cuda_version}, SM {major}.{minor})", flush=True)
    subprocess.run([*pip, "install", "--no-build-isolation", "--no-cache-dir", "--no-binary=mmcv",
                    "--force-reinstall", "--no-deps", source], check=True, env=env)
    subprocess.run([*pip, "install", pin], check=True)
    subprocess.run(probe, check=True)


def prepare(folder, experiment, cuda_version, toolkit, capability):
    venv = folder / ".venv"
    python = venv / ("Scripts/python.exe" if WINDOWS else "bin/python")
    other_python = venv / ("bin/python" if WINDOWS else "Scripts/python.exe")
    if other_python.exists():
        raise RuntimeError(f"다른 운영체제의 가상환경이 있습니다. 해당 폴더를 옮긴 후 다시 실행하세요. {venv}")
    venv.mkdir(exist_ok=True)
    with (venv / ".setup.lock").open("ab") as lock:
        try:
            if WINDOWS:
                import msvcrt

                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl

                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as exc:
            raise RuntimeError(f"가상환경을 준비 중인 프로세스를 확인하세요. {venv}") from exc

        print(f"[{folder.name}] CUDA {cuda_version} 환경 확인", flush=True)
        if not python.is_file():
            subprocess.run([sys.executable, "-m", "venv", venv], check=True)
        probe = "import sys; raise SystemExit(sys.prefix == sys.base_prefix or sys.version_info[:2] != (3, 12))"
        if subprocess.run([python, "-c", probe]).returncode != 0:
            raise RuntimeError(f"Python 3.12 가상환경을 열 수 없습니다. 기존 폴더를 옮긴 후 다시 실행하세요. {venv}")
        pip = [python, "-m", "pip", "--disable-pip-version-check", "--quiet"]
        if subprocess.run([*pip, "--version"], stdout=subprocess.DEVNULL).returncode != 0:
            subprocess.run([python, "-m", "ensurepip", "--upgrade"], check=True)
        install_requirements(pip, folder / "requirements.txt", cuda_version)
        if experiment in WSL_EXPERIMENTS:
            ensure_extension(python, pip, experiment, toolkit, cuda_version, capability)
        else:
            subprocess.run([python, "-c", TORCH_PROBE, cuda_version], check=True)
        subprocess.run([*pip, "check"], check=True)
    print(f"[{folder.name}] GPU 환경 준비 완료", flush=True)
    return python


def run_in_wsl(experiment, script, args):
    command = ["wsl.exe", "--cd", str(ROOT), "--exec", "bash", "-lc",
               'exec python3.12 ./run_experiment.py "$@"', "run_experiment", experiment]
    if script:
        command.extend([script, *args])
    env = os.environ.copy()
    shared = [env.get("WSLENV", "")]
    shared.extend(name for name in ("CUDA_VISIBLE_DEVICES", "CUDA_DEVICE_ORDER") if name in env)
    env["WSLENV"] = ":".join(filter(None, shared))
    return subprocess.run(command, env=env).returncode


def main():
    experiments = {folder.name[:2]: folder for folder in sorted((ROOT / "experiments").glob("[0-9][0-9]_*"))}
    parser = argparse.ArgumentParser(description="실험별 CUDA 환경을 설치·검증하고 지정한 스크립트를 실행합니다.")
    parser.add_argument("experiment", choices=[*experiments, "all"])
    parser.add_argument("script", nargs="?", choices=["train.py", "predict.py", "evaluate.py", "benchmark.py", "export.py"])
    parser.add_argument("script_args", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    if args.experiment == "all" and args.script:
        parser.error("all은 환경 설치·검증에만 사용합니다.")
    if sys.version_info[:2] != (3, 12) or platform.machine().lower() not in {"amd64", "x86_64"}:
        parser.error("x64용 Python 3.12로 실행하세요.")
    if not WINDOWS and (sys.platform != "linux" or "wsl2" not in platform.release().lower()):
        parser.error("Windows 또는 Ubuntu WSL2에서 실행하세요.")
    if WINDOWS and args.experiment in WSL_EXPERIMENTS:
        return run_in_wsl(args.experiment, args.script, args.script_args)

    local_experiments = [key for key in experiments if (key in WSL_EXPERIMENTS) != WINDOWS]
    selected = local_experiments if args.experiment == "all" else [args.experiment]
    if args.experiment != "all" and args.experiment not in local_experiments:
        parser.error(f"실험 {args.experiment}은 Windows에서 실행하세요.")

    name, driver, capability = detect_gpu()
    versions = compatible_cuda(driver, capability)
    toolkits = {} if WINDOWS else find_toolkits(versions)
    cuda_version = next((version for version in versions if version in toolkits), versions[0])
    print(f"{name} (SM {capability[0]}.{capability[1]}) → CUDA {cuda_version}", flush=True)
    failures = []
    for experiment in selected:
        folder = experiments[experiment]
        try:
            python = prepare(folder, experiment, cuda_version, toolkits.get(cuda_version), capability)
            if args.script:
                return subprocess.run([python, args.script, *args.script_args], cwd=folder).returncode
        except (OSError, RuntimeError, subprocess.CalledProcessError) as exc:
            print(f"[{folder.name}] 준비 실패. {exc}", file=sys.stderr, flush=True)
            failures.append(experiment)
    if args.experiment == "all" and WINDOWS and run_in_wsl("all", None, []) != 0:
        print("WSL2 실험 준비 실패. 기본 Ubuntu WSL2 배포판과 Python 3.12를 확인하세요.", file=sys.stderr)
        failures.append("WSL2")
    return int(bool(failures))


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError) as error:
        print(error, file=sys.stderr)
        raise SystemExit(1) from None
