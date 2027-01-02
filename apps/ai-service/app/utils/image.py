import base64
import cv2
import numpy as np
from fastapi import HTTPException, status

from app.core.config import settings


# No camera sends anything narrower, and the detector fails once a side rounds down to nothing.
MIN_IMAGE_SIDE = 32


def decode_base64_image(data: str) -> np.ndarray:
    """Decode base64 JPEG/PNG into BGR OpenCV ndarray with strict size limits. Never logs payload."""
    raw_b64 = data.split(",", 1)[1] if "," in data else data
    if len(raw_b64) > int(settings.ai_max_payload_bytes * 1.4):
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail={"code": "PAYLOAD_TOO_LARGE"},
        )
    try:
        img_bytes = base64.b64decode(raw_b64, validate=True)
    except Exception:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail={"code": "INVALID_IMAGE_ENCODING"},
        )

    if len(img_bytes) > settings.ai_max_payload_bytes:
        raise HTTPException(
            status_code=status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
            detail={"code": "PAYLOAD_TOO_LARGE"},
        )

    arr = np.frombuffer(img_bytes, dtype=np.uint8)
    img = cv2.imdecode(arr, cv2.IMREAD_COLOR) if arr.size else None  # OpenCV raises on an empty buffer.
    if img is None or img.size == 0:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail={"code": "INVALID_IMAGE_FORMAT"},
        )

    h, w = img.shape[:2]
    max_dim = settings.ai_max_image_dim
    scale = min(1.0, max_dim / float(max(h, w)))
    if min(h, w) * scale < MIN_IMAGE_SIDE:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail={"code": "INVALID_IMAGE_FORMAT"},
        )
    if scale < 1.0:
        img = cv2.resize(img, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
    return img

