# 차량 번호판 검출·인식 모델 비교

실험마다 Python 3.12 가상환경을 사용합니다. 각 실험 폴더의 train.py와 configs/train.yaml에 학습 방법을 정의했습니다.

| 실험 | 모델 구성 | 의존성 설치 환경 |
| --- | --- | --- |
| 01 | Ultralytics YOLO + 한국어 EasyOCR | Windows |
| 02 | TorchVision SSDLite MobileNetV3-Large + 한국어 EasyOCR | Windows |
| 03 | Ultralytics YOLO + PyTorch CRNN/CTC | Windows |
| 04 | Ultralytics YOLO + PyTorch Transformer OCR | Windows |
| 05 | Transformers Deformable DETR + ResNet-50 | Windows |
| 06 | Transformers DETR + ResNet-50 | Windows |
| 07 | MMDetection DINO + ResNet-50 | WSL2 + MMCV |
| 08 | MMDetection Swin + DETR/DINO | WSL2 + MMCV |
| 09 | Detectron2 ViTDet | WSL2 + Detectron2 |
| 10 | Transformers YOLOS | Windows |
| 11 | timm ViT + Ultralytics YOLO 검출 헤드 | Windows |
| 12 | timm ViT + MMDetection DyHead | WSL2 + MMCV |

01·02는 동일한 한국어 EasyOCR 기준선을 사용하고, 03·04는 OCR 모델을 PyTorch로 학습합니다. 검출기 중심 실험인 05~12는 비교 시 03에서 학습한 CRNN/CTC 체크포인트를 공통으로 연결합니다. 08의 DETR과 DINO는 설정과 결과를 각각 관리합니다. 11·12는 ViT 특징 맵과 검출 헤드를 연결하는 코드가 필요합니다.

## 학습 실행

프로젝트 루트에서 `run_experiment.py`에 실험 번호와 `train.py`를 넘기면, 해당 실험의 GPU 환경을 준비한 뒤 실험 폴더에서 학습을 시작합니다. 기본 설정은 각 폴더의 `configs/train.yaml`에서 읽습니다. 02~12는 `--data`로 데이터 경로를, `--output`으로 결과 경로를 바꿀 수 있습니다. 상대 경로는 실험 폴더를 기준으로 하며, WSL2 실험의 절대 경로는 `/mnt/d/...`처럼 WSL 형식으로 입력합니다.

| 데이터 형식 | 실험 | 필요한 파일 |
| --- | --- | --- |
| YOLO 검출 | 01, 03·04의 detector, 11 | 검출 데이터 루트의 `data.yaml`, `images/{train,val}`, `labels/{train,val}` |
| COCO 검출 | 02, 05~10, 12 | 검출 데이터 루트의 `images/{train,val}`과 `annotations/{train,val}.json`. 카테고리 이름은 `license_plate`를 사용합니다. |
| 번호판 OCR | 03·04의 recognizer | 인식 데이터 루트의 `train/labels.csv`, `val/labels.csv`와 해당 이미지. CSV 열은 `image,text`이며 이미지 경로는 각 split 폴더를 기준으로 합니다. |

03·04의 기본 단계는 `recognizer`입니다. YOLO 검출기를 따로 학습할 때 `--stage detector`를 사용합니다. 08의 기본 구성은 `dino`이며, `--variant detr`로 Swin-DETR을 학습할 수 있습니다.

```powershell
# 03번 OCR 학습 (Windows)
py -3.12 .\run_experiment.py 03 train.py --stage recognizer
# 08번 Swin-DETR 학습 (기본 WSL2 배포판에서 실행)
py -3.12 .\run_experiment.py 08 train.py --variant detr
```

결과는 기본적으로 각 실험의 `outputs/train/` 아래에 쓰입니다. 11은 timm ViT에 Ultralytics 검출 헤드를, 12는 timm ViT에 DyHead와 ATSS 헤드를 연결합니다. 09의 기본 ViTDet은 384차원 모델이며, 선택한 구조와 일치하는 체크포인트는 설정의 `checkpoint`에 지정할 수 있습니다.

## GPU 환경 설치

NVIDIA 드라이버와 x64 Python 3.12가 설치된 PC에서 프로젝트 루트의 다음 명령을 실행합니다. 실험 번호만 넘기면 해당 폴더의 `.venv`에 설치·검증하고, `all`을 넘기면 전체 실험을 준비합니다. 새 PC의 가상환경은 그 PC에서 생성합니다. 첫 설치에는 인터넷 연결이 필요합니다. `train.py` 외에도 `predict.py`, `evaluate.py`, `benchmark.py`, `export.py`를 같은 방식으로 실행할 수 있습니다.

```powershell
py -3.12 .\run_experiment.py 01
py -3.12 .\run_experiment.py all
```

설치 스크립트는 첫 번째 CUDA GPU의 아키텍처와 드라이버가 지원하는 CUDA 버전을 확인해 다음 조합 중 하나를 선택합니다. 이미 설치된 패키지는 요구 버전을 충족하면 재사용합니다. 여러 GPU 중 하나를 선택할 때는 실행 전에 `CUDA_VISIBLE_DEVICES`를 설정합니다.

| CUDA 휠 | Windows PyTorch / TorchVision | WSL2 PyTorch / TorchVision |
| --- | --- | --- |
| 13.2 | 2.15.0 / 0.29.1 | 2.12.1 / 0.27.1 |
| 13.0 또는 12.6 | 2.14.0 / 0.29.0 | 2.12.1 / 0.27.1 |

Windows 실험은 CUDA PyTorch 휠로 실행할 수 있습니다. 05는 `use_kernels=False`로 PyTorch 기본 연산을 사용합니다. 성능 비교에 사용한 운영 환경과 PyTorch 버전을 함께 기록합니다.

## WSL2에서 CUDA 확장 설치

Windows에서 07·08·09·12를 지정하면 기본 Ubuntu WSL2 배포판에서 실행합니다. Ubuntu에 Python 3.12와 `venv` 모듈이 필요합니다. CUDA 확장 최초 빌드에는 선택된 휠과 같은 버전의 CUDA Toolkit(`nvcc`), C++ 빌드 도구, Python 3.12 개발 헤더가 필요하며, 09는 Git도 필요합니다. `nvcc`를 `PATH`에 추가하거나 `CUDA_HOME`을 설정할 수 있습니다. 설치 스크립트는 이 도구를 감지해 GPU 아키텍처에 맞게 MMCV 2.1.0(07·08·12) 또는 지정된 Detectron2 커밋(09)을 빌드합니다. CUDA 연산 검증을 통과한 확장은 재사용합니다.

```bash
# Ubuntu WSL2에서 직접 실행하면 WSL2 실험 4개를 준비합니다.
python3.12 run_experiment.py all
```

- [PyTorch 버전별 CUDA 휠](https://pytorch.org/get-started/previous-versions/)
- [NVIDIA CUDA on WSL 설치 가이드](https://docs.nvidia.com/cuda/wsl-user-guide/)
- [MMCV 빌드 가이드](https://mmcv.readthedocs.io/en/latest/get_started/build.html)
- [Detectron2 설치 가이드](https://detectron2.readthedocs.io/en/latest/tutorials/install.html)
