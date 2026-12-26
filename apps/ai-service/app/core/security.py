import hmac
import uuid
from fastapi import Header, HTTPException, status

from app.core.config import settings


def verify_service_key(
    x_service_key: str | None = Header(default=None, alias="X-Service-Key"),
    x_correlation_id: str | None = Header(default=None, alias="X-Correlation-Id"),
) -> str:
    if not x_service_key or not hmac.compare_digest(x_service_key, settings.ai_internal_secret):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail={"code": "INVALID_SERVICE_KEY"},
        )
    return x_correlation_id.strip()[:64] if x_correlation_id else str(uuid.uuid4())

