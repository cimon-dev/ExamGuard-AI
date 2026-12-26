from fastapi import APIRouter, Request, status
from fastapi.responses import JSONResponse

router = APIRouter(tags=["health"])


@router.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "service": "examguard-ai-service"}


@router.get("/ready")
def ready(request: Request):
    adapter = getattr(request.app.state, "face_adapter", None)
    is_ready = bool(adapter and adapter.is_loaded)
    if not is_ready:
        return JSONResponse(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            content={"status": "LOADING", "ready": False},
        )
    return {
        "status": "READY",
        "ready": True,
        "modelName": adapter.model_name,
        "modelVersion": adapter.model_version,
    }

