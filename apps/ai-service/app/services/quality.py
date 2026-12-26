import cv2
import numpy as np

from app.schemas.face import QualityMetrics

MIN_BLUR_VARIANCE = 35.0
MIN_BRIGHTNESS = 40.0
MAX_BRIGHTNESS = 225.0
MIN_FACE_RATIO = 0.03


def evaluate_image_quality(
    image_bgr: np.ndarray,
    bbox: tuple[float, float, float, float] | None = None,
) -> QualityMetrics:
    gray = cv2.cvtColor(image_bgr, cv2.COLOR_BGR2GRAY)
    h, w = gray.shape[:2]
    total_area = float(max(1, h * w))

    roi = gray
    face_ratio = 0.0
    if bbox is not None:
        x1, y1, x2, y2 = [int(v) for v in bbox]
        x1, y1 = max(0, x1), max(0, y1)
        x2, y2 = min(w, x2), min(h, y2)
        if x2 > x1 and y2 > y1:
            roi = gray[y1:y2, x1:x2]
            face_ratio = float((x2 - x1) * (y2 - y1)) / total_area

    blur = float(cv2.Laplacian(roi, cv2.CV_64F).var())
    brightness = float(np.mean(roi))

    reason = None
    passed = True
    if brightness < MIN_BRIGHTNESS:
        passed = False
        reason = "TOO_DARK"
    elif brightness > MAX_BRIGHTNESS:
        passed = False
        reason = "TOO_BRIGHT"
    elif blur < MIN_BLUR_VARIANCE:
        passed = False
        reason = "TOO_BLURRY"
    elif bbox is not None and face_ratio < MIN_FACE_RATIO:
        passed = False
        reason = "FACE_TOO_SMALL"

    return QualityMetrics(
        blur=round(blur, 2),
        brightness=round(brightness, 2),
        faceSizeRatio=round(face_ratio, 4),
        passed=passed,
        reasonCode=reason,
    )

