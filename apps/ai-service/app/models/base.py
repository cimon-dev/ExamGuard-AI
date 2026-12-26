from abc import ABC, abstractmethod
from dataclasses import dataclass
import numpy as np


@dataclass
class DetectedFace:
    bbox: tuple[float, float, float, float]  # x1, y1, x2, y2
    det_score: float
    embedding: np.ndarray  # L2-normalized float32 vector
    kps: np.ndarray | None = None  # 5 facial keypoints


class FaceModelAdapter(ABC):
    @property
    @abstractmethod
    def model_name(self) -> str:
        ...

    @property
    @abstractmethod
    def model_version(self) -> str:
        ...

    @property
    @abstractmethod
    def is_loaded(self) -> bool:
        ...

    @abstractmethod
    def load(self) -> None:
        ...

    @abstractmethod
    def detect_and_embed(self, image_bgr: np.ndarray) -> list[DetectedFace]:
        ...

