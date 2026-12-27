from contextlib import asynccontextmanager
import logging
from fastapi import FastAPI, Request, status
from fastapi.responses import JSONResponse
from starlette.middleware.base import BaseHTTPMiddleware

from app.api.routes import health, internal
from app.core.config import settings
from app.models.insightface_adapter import InsightFaceAdapter
from app.services.liveness import LivenessAnalyzer

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s %(message)s",
)
logger = logging.getLogger("examguard.ai")


class PayloadSizeLimitMiddleware(BaseHTTPMiddleware):
    """Enforces strict total HTTP payload limit (<= 8 MB) in RAM before JSON parsing."""

    def __init__(self, app, max_bytes: int) -> None:
        super().__init__(app)
        self._max_bytes = max_bytes

    async def dispatch(self, request: Request, call_next):
        content_length = request.headers.get("content-length")
        if content_length is not None:
            try:
                if int(content_length) > self._max_bytes:
                    return JSONResponse(
                        status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                        content={"detail": {"code": "PAYLOAD_TOO_LARGE"}},
                    )
            except ValueError:
                pass

        body = await request.body()
        if len(body) > self._max_bytes:
            return JSONResponse(
                status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                content={"detail": {"code": "PAYLOAD_TOO_LARGE"}},
            )
        return await call_next(request)


@asynccontextmanager
async def lifespan(app: FastAPI):
    adapter = InsightFaceAdapter(
        model_name=settings.ai_face_model_name,
        use_gpu=settings.ai_use_gpu,
    )
    app.state.face_adapter = adapter
    app.state.liveness_analyzer = LivenessAnalyzer()

    if settings.ai_load_models_on_startup:
        try:
            adapter.load()
        except Exception as exc:
            logger.error("Failed to preload face model during startup: %s", exc)
    yield


app = FastAPI(
    title="ExamGuard AI Service",
    version="0.1.0",
    docs_url=None,
    redoc_url=None,
    openapi_url=None,
    lifespan=lifespan,
)

app.add_middleware(PayloadSizeLimitMiddleware, max_bytes=settings.ai_max_payload_bytes)
app.include_router(health.router)
app.include_router(internal.router)

