from contextlib import asynccontextmanager
import logging
from fastapi import FastAPI

from app.api.routes import health, internal
from app.core.config import settings
from app.models.insightface_adapter import InsightFaceAdapter
from app.services.liveness import LivenessAnalyzer

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(name)s %(message)s",
)
logger = logging.getLogger("examguard.ai")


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

app.include_router(health.router)
app.include_router(internal.router)

