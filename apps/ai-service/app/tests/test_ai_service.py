import base64
import cv2
import numpy as np
from fastapi.testclient import TestClient

from app.core.config import settings
from app.main import app
from app.models.base import DetectedFace, FaceModelAdapter
from app.services.liveness import LivenessEvaluation, evaluate_landmark_sequence
from app.services.quality import evaluate_image_quality


class FakeFaceAdapter(FaceModelAdapter):
    def __init__(self, face_count: int = 1):
        self._face_count = face_count
        self._loaded = True

    @property
    def model_name(self) -> str:
        return "fake_arcface"

    @property
    def model_version(self) -> str:
        return "0.1.0-test"

    @property
    def is_loaded(self) -> bool:
        return self._loaded

    def load(self) -> None:
        self._loaded = True

    def detect_and_embed(self, image_bgr: np.ndarray) -> list[DetectedFace]:
        emb = np.ones(512, dtype=np.float32)
        emb = emb / np.linalg.norm(emb)
        return [
            DetectedFace(bbox=(40.0, 40.0, 220.0, 220.0), det_score=0.99, embedding=emb)
            for _ in range(self._face_count)
        ]


class FakeLivenessAnalyzer:
    def __init__(self, passed: bool = True):
        self._passed = passed

    def evaluate_challenge(self, challenge_type: str, frames_bgr: list[np.ndarray]) -> LivenessEvaluation:
        return LivenessEvaluation(self._passed, 0.92 if self._passed else 0.1, 4.5, "MOCK")


def _make_textured_b64_image(brightness: int = 128) -> str:
    rng = np.random.default_rng(42)
    img = np.clip(rng.normal(brightness, 35, (300, 300, 3)), 0, 255).astype(np.uint8)
    ok, buf = cv2.imencode(".jpg", img)
    assert ok
    return base64.b64encode(buf.tobytes()).decode("ascii")


def test_health_endpoint():
    client = TestClient(app)
    res = client.get("/health")
    assert res.status_code == 200
    assert res.json()["status"] == "UP"


def test_internal_status_requires_service_key():
    app.state.face_adapter = FakeFaceAdapter(1)
    client = TestClient(app)

    res_no_key = client.get("/internal/v1/status")
    assert res_no_key.status_code == 401

    res_bad_key = client.get("/internal/v1/status", headers={"X-Service-Key": "wrong"})
    assert res_bad_key.status_code == 401

    res_ok = client.get(
        "/internal/v1/status",
        headers={"X-Service-Key": settings.ai_internal_secret, "X-Correlation-Id": "trace-1"},
    )
    assert res_ok.status_code == 200
    assert res_ok.json()["ready"] is True
    assert res_ok.json()["modelName"] == "fake_arcface"


def test_enroll_extract_ok_and_multiple_faces():
    client = TestClient(app)
    headers = {"X-Service-Key": settings.ai_internal_secret, "X-Correlation-Id": "trace-2"}
    img_b64 = _make_textured_b64_image()

    app.state.face_adapter = FakeFaceAdapter(1)
    res_ok = client.post("/internal/v1/face/enroll-extract", json={"imageBase64": img_b64}, headers=headers)
    assert res_ok.status_code == 200
    body = res_ok.json()
    assert body["status"] == "OK"
    assert body["faceCount"] == 1
    assert len(body["embedding"]) == 512

    app.state.face_adapter = FakeFaceAdapter(2)
    res_multi = client.post("/internal/v1/face/enroll-extract", json={"imageBase64": img_b64}, headers=headers)
    assert res_multi.status_code == 200
    assert res_multi.json()["status"] == "MULTIPLE_FACES"
    assert res_multi.json()["embedding"] is None


def test_unreadable_images_are_the_callers_fault():
    client = TestClient(app)
    headers = {"X-Service-Key": settings.ai_internal_secret}
    app.state.face_adapter = FakeFaceAdapter(1)
    app.state.liveness_analyzer = FakeLivenessAnalyzer(passed=True)

    def sliver(width: int) -> str:
        return base64.b64encode(cv2.imencode(".png", np.zeros((1, width, 3), np.uint8))[1].tobytes()).decode("ascii")

    for broken in ("data:,", "AAAA", "not base64!", sliver(400), sliver(1300)):
        res = client.post(
            "/internal/v1/face/verify-liveness",
            json={"challengeType": "BLINK", "framesBase64": [broken] * 5},
            headers=headers,
        )
        assert res.status_code == 400, broken[:20]


def test_verify_liveness_pass_and_fail():
    client = TestClient(app)
    headers = {"X-Service-Key": settings.ai_internal_secret}
    frames = [_make_textured_b64_image() for _ in range(5)]

    app.state.face_adapter = FakeFaceAdapter(1)
    app.state.liveness_analyzer = FakeLivenessAnalyzer(passed=True)
    res_pass = client.post(
        "/internal/v1/face/verify-liveness",
        json={"challengeType": "BLINK", "framesBase64": frames},
        headers=headers,
    )
    assert res_pass.status_code == 200
    assert res_pass.json()["livenessPassed"] is True
    assert len(res_pass.json()["embedding"]) == 512

    app.state.liveness_analyzer = FakeLivenessAnalyzer(passed=False)
    res_fail = client.post(
        "/internal/v1/face/verify-liveness",
        json={"challengeType": "BLINK", "framesBase64": frames},
        headers=headers,
    )
    assert res_fail.status_code == 200
    assert res_fail.json()["status"] == "LIVENESS_FAILED"
    assert res_fail.json()["embedding"] is None


def test_quality_rejects_dark_and_blurry_image():
    dark_img = np.zeros((200, 200, 3), dtype=np.uint8)
    q = evaluate_image_quality(dark_img, (20, 20, 180, 180))
    assert q.passed is False
    assert q.reasonCode == "TOO_DARK"


def test_liveness_decision_rules_reject_static_photo_and_accept_blink_and_turn():
    # Static printed photo: near-zero temporal motion
    static_res = evaluate_landmark_sequence("BLINK", [0.30, 0.30, 0.30], [0.0, 0.0, 0.0], motion=0.2)
    assert static_res.passed is False
    assert static_res.detail == "STATIC_FRAMES"

    # Real blink
    blink_res = evaluate_landmark_sequence("BLINK", [0.31, 0.29, 0.16, 0.28, 0.30], [0.0] * 5, motion=3.5)
    assert blink_res.passed is True

    # Real turn left
    left_res = evaluate_landmark_sequence("TURN_LEFT", [0.30] * 5, [0.02, -0.05, -0.25, -0.10, 0.0], motion=4.2)
    assert left_res.passed is True

    # Real turn right
    right_res = evaluate_landmark_sequence("TURN_RIGHT", [0.30] * 5, [-0.01, 0.08, 0.27, 0.12, 0.0], motion=4.0)
    assert right_res.passed is True


def test_quality_rejects_non_frontal_pose_for_enrollment():
    rng = np.random.default_rng(7)
    img = np.clip(rng.normal(130, 35, (300, 300, 3)), 0, 255).astype(np.uint8)
    # Eyes at x=100, x=180 (center=140, half-span=40); nose far off-center at x=175 -> asymmetry=0.875 > 0.48
    kps_profile = np.array([[100, 110], [180, 110], [175, 145], [115, 180], [165, 180]], dtype=np.float32)
    q_bad = evaluate_image_quality(img, (60, 60, 240, 240), kps=kps_profile, require_frontal=True)
    assert q_bad.passed is False
    assert q_bad.reasonCode == "NOT_FRONTAL"

    kps_frontal = np.array([[100, 110], [180, 110], [142, 145], [115, 180], [165, 180]], dtype=np.float32)
    q_ok = evaluate_image_quality(img, (60, 60, 240, 240), kps=kps_frontal, require_frontal=True)
    assert q_ok.passed is True


def test_payload_limit_rejects_over_8mb_and_never_logs_biometrics(caplog):
    client = TestClient(app)
    headers = {"X-Service-Key": settings.ai_internal_secret, "X-Correlation-Id": "trace-limit"}
    app.state.face_adapter = FakeFaceAdapter(1)

    oversized_payload = {"imageBase64": "A" * (settings.ai_max_payload_bytes + 1024)}
    res_big = client.post("/internal/v1/face/enroll-extract", json=oversized_payload, headers=headers)
    assert res_big.status_code == 413

    img_b64 = _make_textured_b64_image()
    with caplog.at_level("INFO"):
        res_ok = client.post("/internal/v1/face/enroll-extract", json={"imageBase64": img_b64}, headers=headers)
    assert res_ok.status_code == 200
    combined_logs = "\n".join(r.getMessage() for r in caplog.records)
    assert img_b64[:24] not in combined_logs
    assert "0.044194" not in combined_logs


def test_proctoring_analyze_frame_states_and_head_pose():
    client = TestClient(app)
    headers = {"X-Service-Key": settings.ai_internal_secret, "X-Correlation-Id": "trace-proc"}
    img_b64 = _make_textured_b64_image()

    # 1. Obstructed (pitch black) -> OBSTRUCTED
    dark = np.zeros((240, 320, 3), dtype=np.uint8)
    _, dark_buf = cv2.imencode(".jpg", dark)
    dark_b64 = base64.b64encode(dark_buf.tobytes()).decode("ascii")
    app.state.face_adapter = FakeFaceAdapter(0)
    res_obs = client.post("/internal/v1/proctoring/analyze-frame", json={"imageBase64": dark_b64}, headers=headers)
    assert res_obs.status_code == 200
    assert res_obs.json()["status"] == "OBSTRUCTED"
    assert "CAMERA_OBSTRUCTED" in res_obs.json()["flags"]

    # 2. Multiple faces -> MULTIPLE_FACES
    app.state.face_adapter = FakeFaceAdapter(2)
    res_multi = client.post("/internal/v1/proctoring/analyze-frame", json={"imageBase64": img_b64}, headers=headers)
    assert res_multi.status_code == 200
    assert res_multi.json()["status"] == "MULTIPLE_FACES"
    assert res_multi.json()["faceCount"] == 2
    assert res_multi.json()["embedding"] is None

    # 3. Single face -> OK with embedding
    app.state.face_adapter = FakeFaceAdapter(1)
    res_ok = client.post("/internal/v1/proctoring/analyze-frame", json={"imageBase64": img_b64}, headers=headers)
    assert res_ok.status_code == 200
    assert res_ok.json()["status"] == "OK"
    assert len(res_ok.json()["embedding"]) == 512

