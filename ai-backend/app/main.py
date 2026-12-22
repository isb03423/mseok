from collections.abc import AsyncIterator
from contextlib import asynccontextmanager
from typing import Any

from fastapi import FastAPI
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException
from starlette.requests import Request

from app.camera_stream import configured_camera
from app.camera_stream import router as playback_router
from app.field import router
from app.live_plate import live_plate_detection
from app.live_plate import router as live_plate_router
from providers.plate_ocr import BUNDLE_VERSION, load_plate_inference


@asynccontextmanager
async def lifespan(application: FastAPI) -> AsyncIterator[None]:
    inference = load_plate_inference()
    camera = configured_camera()
    with live_plate_detection(camera, inference) as detection:
        application.state.camera_stream = camera
        application.state.plate_inference = inference
        application.state.live_plate_detection = detection
        try:
            yield
        finally:
            application.state.camera_stream = None
            application.state.plate_inference = None
            application.state.live_plate_detection = None


app = FastAPI(title="명석한지성 AI 백엔드", lifespan=lifespan)
app.include_router(router)
app.include_router(playback_router)
app.include_router(live_plate_router)


@app.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok"}


@app.get("/health/models")
def model_health(request: Request) -> dict[str, Any]:
    readiness = (
        {"status": "ready", "modelVersion": BUNDLE_VERSION}
        if getattr(request.app.state, "plate_inference", None) is not None
        else {"status": "notConfigured"}
    )
    return {"recognition": readiness, "detection": readiness}


def problem(status: int, code: str, detail: str) -> JSONResponse:
    return JSONResponse(
        {"type": "about:blank", "status": status, "code": code, "detail": detail},
        status_code=status,
        media_type="application/problem+json",
    )


@app.exception_handler(HTTPException)
async def handle_http_error(_: Request, exception: HTTPException) -> JSONResponse:
    codes = {
        400: "INVALID_INPUT",
        401: "UNAUTHORIZED",
        404: "RESOURCE_NOT_FOUND",
        405: "METHOD_NOT_ALLOWED",
        413: "PAYLOAD_TOO_LARGE",
        415: "UNSUPPORTED_MEDIA_TYPE",
        502: "FIELD_SERVICE_ERROR",
        503: "FIELD_SERVICE_UNAVAILABLE",
    }
    return problem(exception.status_code, codes.get(exception.status_code, "HTTP_ERROR"), str(exception.detail))


@app.exception_handler(RequestValidationError)
async def handle_invalid_request(_: Request, __: RequestValidationError) -> JSONResponse:
    return problem(400, "INVALID_INPUT", "입력값이 올바르지 않습니다.")
