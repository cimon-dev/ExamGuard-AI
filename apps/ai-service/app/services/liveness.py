from dataclasses import dataclass
import math
import cv2
import numpy as np

# MediaPipe FaceMesh eye landmark indices (6 points per eye for EAR)
LEFT_EYE_IDX = (33, 160, 158, 133, 153, 144)
RIGHT_EYE_IDX = (362, 385, 387, 263, 373, 380)
NOSE_TIP_IDX = 1
LEFT_CHEEK_IDX = 234
RIGHT_CHEEK_IDX = 454


@dataclass
class LivenessEvaluation:
    passed: bool
    score: float
    motion_delta: float
    detail: str


def compute_ear(landmarks: np.ndarray, indices: tuple[int, int, int, int, int, int]) -> float:
    """Eye Aspect Ratio (Soukupová & Čech): drops sharply when eyelid closes."""
    p1, p2, p3, p4, p5, p6 = [landmarks[i] for i in indices]
    v1 = float(np.linalg.norm(p2 - p6))
    v2 = float(np.linalg.norm(p3 - p5))
    horiz = float(np.linalg.norm(p1 - p4)) + 1e-6
    return (v1 + v2) / (2.0 * horiz)


def compute_yaw_ratio(landmarks: np.ndarray) -> float:
    """Normalized horizontal nose position between cheeks. ~0.0 frontal, negative=left, positive=right."""
    nose_x = float(landmarks[NOSE_TIP_IDX][0])
    left_x = float(landmarks[LEFT_CHEEK_IDX][0])
    right_x = float(landmarks[RIGHT_CHEEK_IDX][0])
    span = abs(right_x - left_x) + 1e-6
    center = (left_x + right_x) / 2.0
    return (nose_x - center) / (span / 2.0)


def compute_temporal_motion(frames_bgr: list[np.ndarray]) -> float:
    """Mean absolute normalized difference across consecutive grayscale frames to reject identical static photos."""
    if len(frames_bgr) < 2:
        return 0.0
    diffs: list[float] = []
    prev = cv2.cvtColor(cv2.resize(frames_bgr[0], (160, 120)), cv2.COLOR_BGR2GRAY).astype(np.float32)
    for frame in frames_bgr[1:]:
        curr = cv2.cvtColor(cv2.resize(frame, (160, 120)), cv2.COLOR_BGR2GRAY).astype(np.float32)
        diffs.append(float(np.mean(np.abs(curr - prev))))
        prev = curr
    return float(np.mean(diffs)) if diffs else 0.0


class LivenessAnalyzer:
    """Active Liveness challenge analyzer using MediaPipe FaceMesh landmarks + temporal motion."""

    def __init__(self) -> None:
        self._face_mesh = None

    def _get_mesh(self):
        if self._face_mesh is None:
            import mediapipe as mp

            self._face_mesh = mp.solutions.face_mesh.FaceMesh(
                static_image_mode=True,
                max_num_faces=1,
                refine_landmarks=False,
                min_detection_confidence=0.5,
            )
        return self._face_mesh

    def evaluate_challenge(
        self,
        challenge_type: str,
        frames_bgr: list[np.ndarray],
    ) -> LivenessEvaluation:
        motion = compute_temporal_motion(frames_bgr)
        # Identical or near-identical static frames indicate printed/static spoof
        if motion < 1.2:
            return LivenessEvaluation(
                passed=False,
                score=0.05,
                motion_delta=round(motion, 3),
                detail="STATIC_FRAMES",
            )

        mesh = self._get_mesh()
        ears: list[float] = []
        yaws: list[float] = []

        for frame in frames_bgr:
            h, w = frame.shape[:2]
            rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
            res = mesh.process(rgb)
            if not res.multi_face_landmarks:
                continue
            lm = res.multi_face_landmarks[0].landmark
            pts = np.array([[p.x * w, p.y * h] for p in lm], dtype=np.float32)
            ear = (compute_ear(pts, LEFT_EYE_IDX) + compute_ear(pts, RIGHT_EYE_IDX)) / 2.0
            yaw = compute_yaw_ratio(pts)
            if not math.isnan(ear):
                ears.append(ear)
            if not math.isnan(yaw):
                yaws.append(yaw)

        if len(ears) < 3:
            return LivenessEvaluation(
                passed=False,
                score=0.1,
                motion_delta=round(motion, 3),
                detail="INSUFFICIENT_LANDMARKS",
            )

        return evaluate_landmark_sequence(challenge_type, ears, yaws, motion)


def evaluate_landmark_sequence(
    challenge_type: str,
    ears: list[float],
    yaws: list[float],
    motion: float,
) -> LivenessEvaluation:
    """Pure decision logic (unit-testable without MediaPipe runtime)."""
    if motion < 1.2:
        return LivenessEvaluation(False, 0.05, round(motion, 3), "STATIC_FRAMES")

    if challenge_type == "BLINK":
        max_ear = max(ears)
        min_ear = min(ears)
        drop = max_ear - min_ear
        # Blink requires clear eye closure dip (min < 0.22 and drop >= 0.055)
        passed = min_ear < 0.22 and drop >= 0.055
        score = min(1.0, max(0.0, drop / 0.12))
        return LivenessEvaluation(passed, round(score, 4), round(motion, 3), "BLINK_EVALUATED")

    if challenge_type == "TURN_LEFT":
        yaw_shift = min(yaws) - max(yaws)  # negative shift
        passed = min(yaws) <= -0.18 and abs(yaw_shift) >= 0.14
        score = min(1.0, max(0.0, abs(min(0.0, min(yaws))) / 0.35))
        return LivenessEvaluation(passed, round(score, 4), round(motion, 3), "TURN_LEFT_EVALUATED")

    if challenge_type == "TURN_RIGHT":
        yaw_shift = max(yaws) - min(yaws)
        passed = max(yaws) >= 0.18 and yaw_shift >= 0.14
        score = min(1.0, max(0.0, max(0.0, max(yaws)) / 0.35))
        return LivenessEvaluation(passed, round(score, 4), round(motion, 3), "TURN_RIGHT_EVALUATED")

    return LivenessEvaluation(False, 0.0, round(motion, 3), "UNKNOWN_CHALLENGE")

