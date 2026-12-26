"""
ExamGuard AI — Face Verification Model Benchmark (Phase 1 PoC)
Compares ArcFace (InsightFace buffalo_s & buffalo_l) vs FaceNet (InceptionResnetV1 VGGFace2)
on the official Labeled Faces in the Wild (LFW) test pairs dataset.

Computes: Detection Rate, FAR, FRR, TAR@FAR=1%, TAR@FAR=0.1%, EER, ROC AUC, Optimal Threshold,
and per-image CPU inference latency (mean, p50, p95 ms).
"""

import json
import os
import time
from pathlib import Path
import cv2
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import numpy as np
from sklearn.datasets import fetch_lfw_pairs
from sklearn.metrics import roc_auc_score, roc_curve
import torch
from facenet_pytorch import InceptionResnetV1, MTCNN
from insightface.app import FaceAnalysis

OUTPUT_DIR = Path(os.environ.get("BENCHMARK_OUTPUT_DIR", "/output"))
MAX_PAIRS = int(os.environ.get("BENCHMARK_MAX_PAIRS", "400"))  # Balanced genuine/impostor subset (or 1000 full)


def l2_normalize(vec: np.ndarray) -> np.ndarray:
    norm = float(np.linalg.norm(vec)) + 1e-12
    return (vec / norm).astype(np.float32)


def compute_biometric_metrics(labels: np.ndarray, scores: np.ndarray) -> dict:
    fpr, tpr, thresholds = roc_curve(labels, scores)
    fnr = 1.0 - tpr
    auc = float(roc_auc_score(labels, scores))

    # Equal Error Rate (EER)
    eer_idx = int(np.nanargmin(np.abs(fnr - fpr)))
    eer = float((fpr[eer_idx] + fnr[eer_idx]) / 2.0)
    eer_threshold = float(thresholds[eer_idx])

    # TAR @ FAR <= 1%
    valid_1pct = np.where(fpr <= 0.01)[0]
    if len(valid_1pct) > 0:
        idx_1 = int(valid_1pct[-1])
        tar_at_far_1 = float(tpr[idx_1])
        far_at_1 = float(fpr[idx_1])
        frr_at_1 = float(fnr[idx_1])
        thresh_far_1 = float(thresholds[idx_1])
    else:
        tar_at_far_1, far_at_1, frr_at_1, thresh_far_1 = 0.0, 0.0, 1.0, 1.0

    # TAR @ FAR <= 0.1%
    valid_01pct = np.where(fpr <= 0.001)[0]
    tar_at_far_01 = float(tpr[int(valid_01pct[-1])]) if len(valid_01pct) > 0 else 0.0

    return {
        "auc": round(auc, 5),
        "eer": round(eer, 5),
        "eerThreshold": round(eer_threshold, 4),
        "tarAtFar1Pct": round(tar_at_far_1, 5),
        "actualFarAt1Pct": round(far_at_1, 5),
        "frrAtFar1Pct": round(frr_at_1, 5),
        "thresholdAtFar1Pct": round(thresh_far_1, 4),
        "tarAtFar01Pct": round(tar_at_far_01, 5),
        "fprCurve": fpr.tolist(),
        "tprCurve": tpr.tolist(),
        "thresholdsCurve": thresholds.tolist(),
    }


def load_lfw_balanced_pairs(max_pairs: int):
    print(f"[LFW] Fetching official LFW test pairs (max_pairs={max_pairs})...")
    data_home = os.environ.get("SCIKIT_LEARN_DATA", "/models/sklearn_data")
    lfw = fetch_lfw_pairs(subset="test", color=True, resize=1.0, data_home=data_home)
    pairs = lfw.pairs  # shape (N, 2, H, W, 3) float in [0, 1] or [0, 255]
    targets = lfw.target  # 1 = same person, 0 = different person

    pos_idx = np.where(targets == 1)[0]
    neg_idx = np.where(targets == 0)[0]
    half = min(len(pos_idx), len(neg_idx), max_pairs // 2)
    selected = np.concatenate([pos_idx[:half], neg_idx[:half]])

    img_pairs_bgr = []
    labels = []
    for idx in selected:
        p1, p2 = pairs[idx][0], pairs[idx][1]
        if p1.max() <= 1.0:
            p1 = (p1 * 255.0).clip(0, 255).astype(np.uint8)
            p2 = (p2 * 255.0).clip(0, 255).astype(np.uint8)
        else:
            p1 = p1.clip(0, 255).astype(np.uint8)
            p2 = p2.clip(0, 255).astype(np.uint8)
        # Pad slightly with border so detectors handle tightly-cropped LFW faces reliably
        b1 = cv2.copyMakeBorder(cv2.cvtColor(p1, cv2.COLOR_RGB2BGR), 32, 32, 32, 32, cv2.BORDER_REPLICATE)
        b2 = cv2.copyMakeBorder(cv2.cvtColor(p2, cv2.COLOR_RGB2BGR), 32, 32, 32, 32, cv2.BORDER_REPLICATE)
        img_pairs_bgr.append((b1, b2))
        labels.append(int(targets[idx]))

    print(f"[LFW] Loaded {len(labels)} balanced pairs ({sum(labels)} genuine, {len(labels) - sum(labels)} impostor).")
    return img_pairs_bgr, np.array(labels, dtype=np.int32)


def eval_insightface(model_name: str, pairs_bgr, labels: np.ndarray) -> dict:
    print(f"\n[Benchmark] Evaluating InsightFace ({model_name}) on CPU...")
    app = FaceAnalysis(
        name=model_name,
        root=os.environ.get("INSIGHTFACE_HOME", "/models/insightface"),
        providers=["CPUExecutionProvider"],
    )
    app.prepare(ctx_id=-1, det_size=(256, 256))

    scores = []
    valid_labels = []
    latencies_ms = []
    failed_pairs = 0

    for (img1, img2), label in zip(pairs_bgr, labels):
        t0 = time.perf_counter()
        f1 = app.get(img1)
        t1 = time.perf_counter()
        f2 = app.get(img2)
        t2 = time.perf_counter()
        latencies_ms.append((t1 - t0) * 1000.0)
        latencies_ms.append((t2 - t1) * 1000.0)

        if not f1 or not f2:
            failed_pairs += 1
            continue

        e1 = l2_normalize(f1[0].normed_embedding)
        e2 = l2_normalize(f2[0].normed_embedding)
        sim = float(np.dot(e1, e2))
        scores.append(sim)
        valid_labels.append(label)

    metrics = compute_biometric_metrics(np.array(valid_labels), np.array(scores))
    return {
        "model": f"InsightFace-{model_name} (ArcFace)",
        "license": "InsightFace Pretrained Weights: Non-Commercial Research Only (MIT code)",
        "totalPairs": int(len(labels)),
        "evaluatedPairs": int(len(valid_labels)),
        "detectionRate": round(len(valid_labels) / max(1, len(labels)), 4),
        "latencyMeanMs": round(float(np.mean(latencies_ms)), 2),
        "latencyP50Ms": round(float(np.percentile(latencies_ms, 50)), 2),
        "latencyP95Ms": round(float(np.percentile(latencies_ms, 95)), 2),
        **metrics,
    }


def eval_facenet(pairs_bgr, labels: np.ndarray) -> dict:
    print("\n[Benchmark] Evaluating FaceNet (InceptionResnetV1 VGGFace2 + MTCNN) on CPU...")
    device = torch.device("cpu")
    mtcnn = MTCNN(image_size=160, margin=14, device=device, keep_all=False)
    resnet = InceptionResnetV1(pretrained="vggface2").eval().to(device)

    scores = []
    valid_labels = []
    latencies_ms = []

    with torch.no_grad():
        for (img1, img2), label in zip(pairs_bgr, labels):
            rgb1 = cv2.cvtColor(img1, cv2.COLOR_BGR2RGB)
            rgb2 = cv2.cvtColor(img2, cv2.COLOR_BGR2RGB)

            t0 = time.perf_counter()
            c1 = mtcnn(rgb1)
            e1_t = resnet(c1.unsqueeze(0)) if c1 is not None else None
            t1 = time.perf_counter()

            c2 = mtcnn(rgb2)
            e2_t = resnet(c2.unsqueeze(0)) if c2 is not None else None
            t2 = time.perf_counter()

            latencies_ms.append((t1 - t0) * 1000.0)
            latencies_ms.append((t2 - t1) * 1000.0)

            if e1_t is None or e2_t is None:
                continue

            e1 = l2_normalize(e1_t.squeeze(0).numpy())
            e2 = l2_normalize(e2_t.squeeze(0).numpy())
            scores.append(float(np.dot(e1, e2)))
            valid_labels.append(label)

    metrics = compute_biometric_metrics(np.array(valid_labels), np.array(scores))
    return {
        "model": "FaceNet (InceptionResnetV1 VGGFace2)",
        "license": "MIT code; VGGFace2 pretrained weights for academic research",
        "totalPairs": int(len(labels)),
        "evaluatedPairs": int(len(valid_labels)),
        "detectionRate": round(len(valid_labels) / max(1, len(labels)), 4),
        "latencyMeanMs": round(float(np.mean(latencies_ms)), 2),
        "latencyP50Ms": round(float(np.percentile(latencies_ms, 50)), 2),
        "latencyP95Ms": round(float(np.percentile(latencies_ms, 95)), 2),
        **metrics,
    }


def save_plots(results: list[dict], out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    # 1. ROC Comparison
    fig, ax = plt.subplots(figsize=(6.5, 4.5), dpi=150)
    styles = [("#2457A6", "-"), ("#17191C", "--"), ("#68707A", ":")]
    for res, (color, ls) in zip(results, styles):
        ax.plot(
            res["fprCurve"],
            res["tprCurve"],
            color=color,
            linestyle=ls,
            linewidth=1.8,
            label=f"{res['model']} (AUC={res['auc']:.4f}, EER={res['eer']*100:.2f}%)",
        )
    ax.axvline(0.01, color="#B42318", linestyle=":", linewidth=1.0, label="Target FAR = 1%")
    ax.set_xlim(0.0, 0.20)
    ax.set_ylim(0.70, 1.01)
    ax.set_xlabel("False Acceptance Rate (FAR)")
    ax.set_ylabel("True Acceptance Rate (TAR)")
    ax.set_title("LFW Verification ROC Comparison (Zoomed FAR <= 20%)")
    ax.grid(True, color="#DDE1E6", linewidth=0.7)
    ax.legend(loc="lower right", frameon=True, fontsize=8)
    fig.tight_layout()
    fig.savefig(out_dir / "roc_comparison.png")
    plt.close(fig)

    # 2. FAR vs FRR for primary recommended model (first result = buffalo_s or best)
    best = max(results, key=lambda r: r["tarAtFar1Pct"])
    fpr = np.array(best["fprCurve"])
    frr = 1.0 - np.array(best["tprCurve"])
    th = np.array(best["thresholdsCurve"])
    mask = (th >= -0.2) & (th <= 1.0)
    fig, ax = plt.subplots(figsize=(6.5, 4.5), dpi=150)
    ax.plot(th[mask], fpr[mask], color="#B42318", linewidth=1.8, label="FAR")
    ax.plot(th[mask], frr[mask], color="#2457A6", linewidth=1.8, label="FRR")
    ax.axvline(best["thresholdAtFar1Pct"], color="#237A4B", linestyle="--", linewidth=1.2,
               label=f"Threshold @ FAR<=1% ({best['thresholdAtFar1Pct']:.3f})")
    ax.set_xlabel("Cosine Similarity Threshold")
    ax.set_ylabel("Error Rate")
    ax.set_title(f"FAR / FRR Curve — {best['model']}")
    ax.grid(True, color="#DDE1E6", linewidth=0.7)
    ax.legend(loc="upper center", frameon=True, fontsize=8)
    fig.tight_layout()
    fig.savefig(out_dir / "far_frr_curve.png")
    plt.close(fig)


def main():
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    pairs_bgr, labels = load_lfw_balanced_pairs(MAX_PAIRS)

    results = [
        eval_insightface("buffalo_s", pairs_bgr, labels),
        eval_insightface("buffalo_l", pairs_bgr, labels),
        eval_facenet(pairs_bgr, labels),
    ]

    save_plots(results, OUTPUT_DIR)

    # Save compact JSON without huge curve arrays
    compact = []
    for r in results:
        row = {k: v for k, v in r.items() if not k.endswith("Curve")}
        compact.append(row)

    summary_path = OUTPUT_DIR / "benchmark_summary.json"
    summary_path.write_text(json.dumps(compact, indent=2), encoding="utf-8")
    print("\n=== BENCHMARK SUMMARY ===")
    print(json.dumps(compact, indent=2))


if __name__ == "__main__":
    main()

