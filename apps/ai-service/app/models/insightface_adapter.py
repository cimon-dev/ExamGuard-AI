import logging
import numpy as np

from app.core.config import settings
from app.models.base import DetectedFace, FaceModelAdapter

logger = logging.getLogger(__name__)


class InsightFaceAdapter(FaceModelAdapter):
    """ArcFace + SCRFD/RetinaFace adapter via InsightFace ONNX Runtime.
    Note: Pretrained InsightFace weights are subject to non-commercial research license.
    """

    def __init__(self, model_name: str | None = None, use_gpu: bool = False):
        self._model_name = model_name or settings.ai_face_model_name
        self._model_version = settings.ai_model_version
        self._use_gpu = use_gpu
        self._app = None
        self._loaded = False

    @property
    def model_name(self) -> str:
        return self._model_name

    @property
    def model_version(self) -> str:
        return self._model_version

    @property
    def is_loaded(self) -> bool:
        return self._loaded

    def load(self) -> None:
        if self._loaded:
            return
        from insightface.app import FaceAnalysis

        providers = (
            ["CUDAExecutionProvider", "CPUExecutionProvider"]
            if self._use_gpu
            else ["CPUExecutionProvider"]
        )
        logger.info("Loading InsightFace model=%s providers=%s", self._model_name, providers)
        app = FaceAnalysis(
            name=self._model_name,
            root=settings.insightface_home,
            allowed_modules=["detection", "recognition"],
            providers=providers,
        )
        app.prepare(ctx_id=0 if self._use_gpu else -1, det_size=(320, 320))
        self._app = app
        self._loaded = True
        logger.info("InsightFace model=%s loaded successfully", self._model_name)

    def detect_and_embed(self, image_bgr: np.ndarray) -> list[DetectedFace]:
        if not self._loaded or self._app is None:
            raise RuntimeError("Face model is not loaded")

        faces = self._app.get(image_bgr)
        results: list[DetectedFace] = []
        for f in faces:
            emb = f.normed_embedding
            if emb is None:
                raw = f.embedding
                norm = float(np.linalg.norm(raw)) + 1e-12
                emb = raw / norm
            bbox = tuple(float(v) for v in f.bbox[:4])
            results.append(
                DetectedFace(
                    bbox=bbox,
                    det_score=float(f.det_score),
                    embedding=np.asarray(emb, dtype=np.float32),
                    kps=np.asarray(f.kps, dtype=np.float32) if getattr(f, "kps", None) is not None else None,
                )
            )
        # Sort by largest bounding box area descending
        results.sort(key=lambda d: (d.bbox[2] - d.bbox[0]) * (d.bbox[3] - d.bbox[1]), reverse=True)
        return results

