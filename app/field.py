import hmac
import json
import os
from http.client import HTTPException as UpstreamHttpError
from typing import Annotated, Any, Literal
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener

from fastapi import APIRouter, Depends, Header, HTTPException, Path
from fastapi import Request as IncomingRequest
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel, Field

from app.camera_stream import CameraStream, get_camera_stream
from providers.plate_ocr import InferenceBusy, InvalidImage, PlateInference, read_image

MAX_IMAGE_REQUEST_BYTES = 8 * 1024 * 1024
MAX_PROVIDER_RESPONSE_BYTES = 1024 * 1024
PROVIDER_TIMEOUT_SECONDS = 5


class NoProviderRedirects(HTTPRedirectHandler):
    def redirect_request(self, req: Request, fp: Any, code: int, msg: str, headers: Any, newurl: str) -> None:
        return None


provider_opener = build_opener(NoProviderRedirects)


def authenticate(x_service_key: Annotated[str | None, Header()] = None) -> None:
    expected = os.environ.get("FIELD_SERVICE_KEY", "")
    if not expected or x_service_key is None or not hmac.compare_digest(expected.encode(), x_service_key.encode()):
        raise HTTPException(status_code=401, detail="현장 연계 인증이 필요합니다.")


router = APIRouter(prefix="/internal", dependencies=[Depends(authenticate)])


class SessionRequest(BaseModel):
    viewerId: Annotated[str | int, Field(union_mode="left_to_right")]
    protocol: Literal["MJPEG"]


class PredictionRequest(BaseModel):
    telemetryWindow: Annotated[list[dict[str, Any]], Field(min_length=1, max_length=500)]
    operatingHours: Annotated[float, Field(ge=0, allow_inf_nan=False)]


def provider_call(
    provider: str,
    path: str,
    method: str = "GET",
    body: bytes | None = None,
    content_type: str = "application/json",
    *,
    timeout: float = PROVIDER_TIMEOUT_SECONDS,
    service_key: str | None = None,
) -> dict[str, Any]:
    base = os.environ.get(f"{provider}_BASE_URL", "").rstrip("/")
    if not base.startswith(("http://", "https://")):
        raise HTTPException(status_code=503, detail="현장 연계 서비스가 설정되지 않았습니다.")
    headers = {"Accept": "application/json"}
    if body is not None:
        headers["Content-Type"] = content_type
    if key := service_key if service_key is not None else os.environ.get(f"{provider}_SERVICE_KEY"):
        headers["X-Service-Key"] = key
    try:
        request = Request(f"{base}{path}", data=body, headers=headers, method=method)
        with provider_opener.open(request, timeout=timeout) as response:
            raw = response.read(MAX_PROVIDER_RESPONSE_BYTES + 1)
        if len(raw) > MAX_PROVIDER_RESPONSE_BYTES:
            raise ValueError("provider response too large")
        payload = json.loads(raw)
        if not isinstance(payload, dict) or ("code" in payload and payload["code"] != "SUCCESS"):
            raise ValueError("invalid provider response")
        result = payload.get("data", payload)
        if not isinstance(result, dict):
            raise TypeError("invalid provider data")
        return _success(result)
    except HTTPError as exc:
        messages = {
            400: "현장 연계 요청 데이터가 올바르지 않습니다.",
            401: "현장 연계 인증에 실패했습니다.",
            403: "현장 연계 접근 권한이 없습니다.",
            404: "요청한 현장 리소스를 찾을 수 없습니다.",
            413: "현장 연계 요청 크기를 초과했습니다.",
            415: "현장 연계 요청 형식이 올바르지 않습니다.",
            503: "현장 연계 서비스를 사용할 수 없습니다.",
        }
        if exc.code in messages:
            raise HTTPException(status_code=exc.code, detail=messages[exc.code]) from None
        raise HTTPException(status_code=502, detail="현장 연계 요청에 실패했습니다.") from None
    # 연결 재설정이나 불완전한 응답도 호출 오류로 변환해 다음 프레임을 계속 처리하게 한다.
    except (OSError, UpstreamHttpError, ValueError, TypeError):
        raise HTTPException(status_code=502, detail="현장 연계 요청에 실패했습니다.") from None


def _success(data: dict[str, Any]) -> dict[str, Any]:
    return {"code": "SUCCESS", "message": "정상적으로 처리되었습니다.", "data": data}


LocalCamera = Annotated[CameraStream | None, Depends(get_camera_stream)]


def require_camera(camera: CameraStream | None) -> CameraStream:
    if camera is None:
        raise HTTPException(503, "카메라가 설정되지 않았습니다.")
    return camera


@router.get("/cameras")
def cameras(facilityId: Annotated[int, Field(gt=0)], camera: LocalCamera) -> dict[str, Any]:
    camera = require_camera(camera)
    return _success({"cameras": [camera.camera()] if facilityId == camera.facility_id else []})


@router.get("/cameras/{cameraId}/status")
def camera_status(cameraId: Annotated[int, Path(gt=0)], camera: LocalCamera) -> dict[str, Any]:
    camera = require_camera(camera)
    if camera.camera_id != cameraId:
        raise HTTPException(404, "카메라를 찾을 수 없습니다.")
    return _success(camera.camera())


@router.post("/cameras/{cameraId}/live-sessions", status_code=201)
def create_session(
    cameraId: Annotated[int, Path(gt=0)], request: SessionRequest, camera: LocalCamera
) -> dict[str, Any]:
    camera = require_camera(camera)
    if camera.camera_id != cameraId:
        raise HTTPException(404, "카메라를 찾을 수 없습니다.")
    return _success(camera.session())


async def image_request(request: IncomingRequest, detection_only: bool) -> dict[str, Any]:
    content_type = request.headers.get("content-type", "")
    if content_type.split(";", 1)[0].lower() not in {"application/json", "multipart/form-data"}:
        raise HTTPException(status_code=415, detail="이미지 요청 형식이 올바르지 않습니다.")
    buffer = bytearray()
    async for chunk in request.stream():
        if len(buffer) + len(chunk) > MAX_IMAGE_REQUEST_BYTES:
            raise HTTPException(status_code=413, detail="이미지 요청 크기를 초과했습니다.")
        buffer.extend(chunk)
    if not buffer:
        raise HTTPException(status_code=400, detail="인식할 이미지가 필요합니다.")
    try:
        raw = read_image(content_type, bytes(buffer))
    except (ValueError, OSError):
        raise HTTPException(400, "인식할 이미지가 올바르지 않습니다.") from None
    inference: PlateInference | None = getattr(request.app.state, "plate_inference", None)
    if inference is None:
        raise HTTPException(503, "번호판 모델이 설정되지 않았습니다.")
    try:
        result = await run_in_threadpool(inference.detect if detection_only else inference.recognize, raw)
    except InvalidImage:
        raise HTTPException(400, "인식할 이미지가 올바르지 않습니다.") from None
    except InferenceBusy:
        raise HTTPException(503, "번호판 모델이 사용 중입니다.") from None
    except (RuntimeError, ValueError, TypeError, IndexError, AttributeError, OSError):
        raise HTTPException(503, "번호판 추론에 실패했습니다.") from None
    return _success(result)


@router.post("/plate-recognitions")
async def recognize(request: IncomingRequest) -> dict[str, Any]:
    return await image_request(request, False)


@router.post("/plate-detections")
async def detect(request: IncomingRequest) -> dict[str, Any]:
    return await image_request(request, True)


@router.post("/equipments/{equipmentId}/predictions")
def predict(equipmentId: Annotated[int, Path(gt=0)], request: PredictionRequest) -> dict[str, Any]:
    return provider_call(
        "EQUIPMENT_PREDICTION",
        f"/internal/equipments/{equipmentId}/predictions",
        "POST",
        request.model_dump_json().encode(),
    )
