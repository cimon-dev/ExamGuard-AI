import logging
import time
from fastapi import APIRouter, Depends, HTTPException, Request, status

from app.core.security import verify_service_key
from app.models.base import FaceModelAdapter
from app.schemas.face import (
    AnalyzeFrameRequest,
    AnalyzeFrameResponse,
    EnrollExtractRequest,
    EnrollExtractResponse,
    HeadPoseEstimate,
    VerifyLivenessRequest,
    VerifyLivenessResponse,
)
from app.services.liveness import LivenessAnalyzer
from app.services.quality import evaluate_image_quality
from app.utils.image import decode_base64_image

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/internal/v1", tags=["internal"])


def _get_adapter(request: Request) -> FaceModelAdapter:
    adapter: FaceModelAdapter | None = getattr(request.app.state, "face_adapter", None)
    if adapter is None or not adapter.is_loaded:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail={"code": "AI_MODEL_NOT_READY"},
        )
    return adapter


@router.get("/status")
def internal_status(
    request: Request,
    correlation_id: str = Depends(verify_service_key),
):
    adapter: FaceModelAdapter | None = getattr(request.app.state, "face_adapter", None)
    ready = bool(adapter and adapter.is_loaded)
    logger.info("Internal status check correlationId=%s ready=%s", correlation_id, ready)
    return {
        "ready": ready,
        "modelName": adapter.model_name if adapter else "none",
        "modelVersion": adapter.model_version if adapter else "0.0.0",
    }


@router.post("/face/enroll-extract", response_model=EnrollExtractResponse)
def enroll_extract(
    payload: EnrollExtractRequest,
    request: Request,
    correlation_id: str = Depends(verify_service_key),
):
    started = time.perf_counter()
    adapter = _get_adapter(request)
    img = decode_base64_image(payload.imageBase64)
    faces = adapter.detect_and_embed(img)

    if len(faces) == 0:
        quality = evaluate_image_quality(img, None)
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("enroll-extract requestId=%s status=NO_FACE latencyMs=%d", correlation_id, latency_ms)
        return EnrollExtractResponse(
            requestId=correlation_id,
            status="NO_FACE",
            faceCount=0,
            quality=quality,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    if len(faces) > 1:
        quality = evaluate_image_quality(img, faces[0].bbox)
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("enroll-extract requestId=%s status=MULTIPLE_FACES count=%d latencyMs=%d", correlation_id, len(faces), latency_ms)
        return EnrollExtractResponse(
            requestId=correlation_id,
            status="MULTIPLE_FACES",
            faceCount=len(faces),
            quality=quality,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    face = faces[0]
    quality = evaluate_image_quality(img, face.bbox, face.kps, require_frontal=True)
    latency_ms = int((time.perf_counter() - started) * 1000)
    if not quality.passed:
        logger.info("enroll-extract requestId=%s status=LOW_QUALITY reason=%s latencyMs=%d", correlation_id, quality.reasonCode, latency_ms)
        return EnrollExtractResponse(
            requestId=correlation_id,
            status="LOW_QUALITY",
            faceCount=1,
            quality=quality,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    logger.info("enroll-extract requestId=%s status=OK latencyMs=%d", correlation_id, latency_ms)
    return EnrollExtractResponse(
        requestId=correlation_id,
        status="OK",
        faceCount=1,
        quality=quality,
        embedding=face.embedding.tolist(),
        modelName=adapter.model_name,
        modelVersion=adapter.model_version,
        latencyMs=latency_ms,
    )


@router.post("/face/verify-liveness", response_model=VerifyLivenessResponse)
def verify_liveness(
    payload: VerifyLivenessRequest,
    request: Request,
    correlation_id: str = Depends(verify_service_key),
):
    started = time.perf_counter()
    adapter = _get_adapter(request)
    liveness_analyzer: LivenessAnalyzer = request.app.state.liveness_analyzer

    frames = [decode_base64_image(b64) for b64 in payload.framesBase64]
    # Run face detection on first/middle/last frames to ensure consistent single face & pick best quality frame
    sample_indices = sorted({0, len(frames) // 2, len(frames) - 1})
    best_face = None
    best_quality = None
    max_face_count = 0

    for idx in sample_indices:
        faces = adapter.detect_and_embed(frames[idx])
        max_face_count = max(max_face_count, len(faces))
        if len(faces) == 1:
            q = evaluate_image_quality(frames[idx], faces[0].bbox)
            if best_quality is None or q.blur > best_quality.blur:
                best_face = faces[0]
                best_quality = q

    if max_face_count == 0 or best_face is None or best_quality is None:
        q = evaluate_image_quality(frames[0], None)
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("verify-liveness requestId=%s status=NO_FACE latencyMs=%d", correlation_id, latency_ms)
        return VerifyLivenessResponse(
            requestId=correlation_id,
            status="NO_FACE",
            livenessPassed=False,
            livenessScore=0.0,
            faceCount=0,
            quality=q,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    if max_face_count > 1:
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("verify-liveness requestId=%s status=MULTIPLE_FACES count=%d latencyMs=%d", correlation_id, max_face_count, latency_ms)
        return VerifyLivenessResponse(
            requestId=correlation_id,
            status="MULTIPLE_FACES",
            livenessPassed=False,
            livenessScore=0.0,
            faceCount=max_face_count,
            quality=best_quality,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    if not best_quality.passed:
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("verify-liveness requestId=%s status=LOW_QUALITY latencyMs=%d", correlation_id, latency_ms)
        return VerifyLivenessResponse(
            requestId=correlation_id,
            status="LOW_QUALITY",
            livenessPassed=False,
            livenessScore=0.0,
            faceCount=1,
            quality=best_quality,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    liveness_eval = liveness_analyzer.evaluate_challenge(payload.challengeType, frames)
    latency_ms = int((time.perf_counter() - started) * 1000)
    resp_status = "OK" if liveness_eval.passed else "LIVENESS_FAILED"
    logger.info(
        "verify-liveness requestId=%s challenge=%s status=%s score=%.3f latencyMs=%d",
        correlation_id,
        payload.challengeType,
        resp_status,
        liveness_eval.score,
        latency_ms,
    )
    return VerifyLivenessResponse(
        requestId=correlation_id,
        status=resp_status,
        livenessPassed=liveness_eval.passed,
        livenessScore=liveness_eval.score,
        faceCount=1,
        quality=best_quality,
        embedding=best_face.embedding.tolist() if liveness_eval.passed else None,
        modelName=adapter.model_name,
        modelVersion=adapter.model_version,
        latencyMs=latency_ms,
    )


@router.post("/proctoring/analyze-frame", response_model=AnalyzeFrameResponse)
def analyze_frame(
    payload: AnalyzeFrameRequest,
    request: Request,
    correlation_id: str = Depends(verify_service_key),
):
    started = time.perf_counter()
    adapter = _get_adapter(request)
    img = decode_base64_image(payload.imageBase64)
    faces = adapter.detect_and_embed(img)
    flags: list[str] = []

    if len(faces) == 0:
        quality = evaluate_image_quality(img, None)
        is_obstructed = quality.brightness < 20.0 and quality.blur < 15.0
        if is_obstructed:
            flags.append("CAMERA_OBSTRUCTED")
            resp_status = "OBSTRUCTED"
        else:
            flags.append("NO_FACE")
            resp_status = "NO_FACE"
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("analyze-frame requestId=%s status=%s latencyMs=%d", correlation_id, resp_status, latency_ms)
        return AnalyzeFrameResponse(
            requestId=correlation_id,
            status=resp_status,
            faceCount=0,
            quality=quality,
            flags=flags,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    if len(faces) > 1:
        quality = evaluate_image_quality(img, faces[0].bbox)
        flags.append("MULTIPLE_FACES")
        latency_ms = int((time.perf_counter() - started) * 1000)
        logger.info("analyze-frame requestId=%s status=MULTIPLE_FACES count=%d latencyMs=%d", correlation_id, len(faces), latency_ms)
        return AnalyzeFrameResponse(
            requestId=correlation_id,
            status="MULTIPLE_FACES",
            faceCount=len(faces),
            quality=quality,
            flags=flags,
            embedding=None,
            modelName=adapter.model_name,
            modelVersion=adapter.model_version,
            latencyMs=latency_ms,
        )

    face = faces[0]
    quality = evaluate_image_quality(img, face.bbox)
    if not quality.passed and quality.reasonCode:
        flags.append(f"LOW_QUALITY_{quality.reasonCode}")

    head_pose = None
    if face.kps is not None and face.kps.shape[0] >= 3:
        left_eye_x = float(face.kps[0][0])
        right_eye_x = float(face.kps[1][0])
        nose_x = float(face.kps[2][0])
        eye_span = abs(right_eye_x - left_eye_x)
        if eye_span > 1e-3:
            mid_x = (left_eye_x + right_eye_x) / 2.0
            yaw = round((nose_x - mid_x) / (eye_span / 2.0), 4)
            looking_away = abs(yaw) > 0.55
            head_pose = HeadPoseEstimate(yaw=yaw, lookingAway=looking_away)
            if looking_away:
                flags.append("HEAD_TURNED_AWAY")

    latency_ms = int((time.perf_counter() - started) * 1000)
    logger.info("analyze-frame requestId=%s status=OK latencyMs=%d", correlation_id, latency_ms)
    return AnalyzeFrameResponse(
        requestId=correlation_id,
        status="OK",
        faceCount=1,
        quality=quality,
        headPose=head_pose,
        flags=flags,
        embedding=face.embedding.tolist(),
        modelName=adapter.model_name,
        modelVersion=adapter.model_version,
        latencyMs=latency_ms,
    )

