from datetime import datetime, timezone
from typing import Literal
from pydantic import BaseModel, Field


class QualityMetrics(BaseModel):
    blur: float
    brightness: float
    faceSizeRatio: float
    passed: bool
    reasonCode: str | None = None


class EnrollExtractRequest(BaseModel):
    imageBase64: str = Field(..., min_length=32)


class EnrollExtractResponse(BaseModel):
    requestId: str
    task: Literal["ENROLL_EXTRACT"] = "ENROLL_EXTRACT"
    status: Literal["OK", "NO_FACE", "MULTIPLE_FACES", "LOW_QUALITY"]
    faceCount: int
    quality: QualityMetrics
    embedding: list[float] | None = None
    modelName: str
    modelVersion: str
    latencyMs: int
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))


class VerifyLivenessRequest(BaseModel):
    challengeType: Literal["BLINK", "TURN_LEFT", "TURN_RIGHT"]
    framesBase64: list[str] = Field(..., min_length=3, max_length=15)


class VerifyLivenessResponse(BaseModel):
    requestId: str
    task: Literal["VERIFY_LIVENESS"] = "VERIFY_LIVENESS"
    status: Literal["OK", "NO_FACE", "MULTIPLE_FACES", "LOW_QUALITY", "LIVENESS_FAILED"]
    livenessPassed: bool
    livenessScore: float
    faceCount: int
    quality: QualityMetrics
    embedding: list[float] | None = None
    modelName: str
    modelVersion: str
    latencyMs: int
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))


class HeadPoseEstimate(BaseModel):
    yaw: float
    lookingAway: bool


class AnalyzeFrameRequest(BaseModel):
    imageBase64: str = Field(..., min_length=32)


class AnalyzeFrameResponse(BaseModel):
    requestId: str
    task: Literal["ANALYZE_FRAME"] = "ANALYZE_FRAME"
    status: Literal["OK", "NO_FACE", "MULTIPLE_FACES", "OBSTRUCTED"]
    faceCount: int
    quality: QualityMetrics
    headPose: HeadPoseEstimate | None = None
    flags: list[str]
    embedding: list[float] | None = None
    modelName: str
    modelVersion: str
    latencyMs: int
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))

