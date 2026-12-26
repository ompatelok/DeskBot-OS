"""Standalone read-only benchmark comparing posture_model_v2.pkl vs posture_model_v3.pkl.

Runs each model in a SEPARATE FRESH SUBPROCESS so both models are never loaded together
in the production HUD. Does not modify either model file.
"""

import json
import os
import subprocess
import sys

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODELS_DIR = os.path.join(AI_DIR, "models")

WORKER_CODE = r"""
import json, os, sys, time
import joblib
import numpy as np

model_path = sys.argv[1]
n_iter = int(sys.argv[2])

def mem_mb():
    rss = priv = -1.0
    if os.name == "nt":
        try:
            import ctypes
            from ctypes import wintypes
            class PMC(ctypes.Structure):
                _fields_ = [
                    ("cb", wintypes.DWORD), ("PageFaultCount", wintypes.DWORD),
                    ("PeakWorkingSetSize", ctypes.c_size_t), ("WorkingSetSize", ctypes.c_size_t),
                    ("QuotaPeakPagedPoolUsage", ctypes.c_size_t), ("QuotaPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t), ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                    ("PagefileUsage", ctypes.c_size_t), ("PeakPagefileUsage", ctypes.c_size_t),
                    ("PrivateUsage", ctypes.c_size_t),
                ]
            pmc = PMC()
            pmc.cb = ctypes.sizeof(pmc)
            kernel32 = ctypes.WinDLL("kernel32")
            psapi = ctypes.WinDLL("psapi")
            kernel32.GetCurrentProcess.restype = wintypes.HANDLE
            psapi.GetProcessMemoryInfo.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD]
            psapi.GetProcessMemoryInfo.restype = wintypes.BOOL
            h = kernel32.GetCurrentProcess()
            if psapi.GetProcessMemoryInfo(h, ctypes.byref(pmc), pmc.cb):
                rss = pmc.WorkingSetSize / (1024.0 * 1024.0)
                priv = pmc.PrivateUsage / (1024.0 * 1024.0)
        except Exception:
            pass
    return rss, priv

rss_before, priv_before = mem_mb()
t0 = time.perf_counter()
bundle = joblib.load(model_path)
load_ms = (time.perf_counter() - t0) * 1000.0
rss_after, priv_after = mem_mb()

rf = bundle["model"] if isinstance(bundle, dict) else bundle
scaler = bundle.get("scaler") if isinstance(bundle, dict) else None
classes = [str(c) for c in getattr(rf, "classes_", [])]

# Deterministic synthetic 14-feature posture vectors (upright, tilted, slouching)
rng = np.random.default_rng(2026)
samples = []
for i in range(60):
    sw = float(rng.uniform(0.18, 0.34))
    nl = float(rng.uniform(0.06, 0.24))
    ratio = nl / (sw + 1e-6)
    ang = float(rng.uniform(-12.0, 12.0))
    samples.append([
        sw, nl, ratio, ang,
        float(rng.uniform(0.42, 0.58)), float(rng.uniform(0.20, 0.45)),
        float(rng.uniform(0.40, 0.56)), float(rng.uniform(0.18, 0.43)),
        float(rng.uniform(0.44, 0.60)), float(rng.uniform(0.18, 0.43)),
        float(rng.uniform(0.30, 0.44)), float(rng.uniform(0.40, 0.58)),
        float(rng.uniform(0.56, 0.70)), float(rng.uniform(0.40, 0.58)),
    ])
X_full = np.asarray(samples, dtype=np.float64)
n_expected = int(getattr(rf, "n_features_in_", X_full.shape[1]))
if n_expected == 10:
    X = X_full[:, 4:14]  # Raw landmarks only (legacy v2 schema)
elif n_expected == X_full.shape[1]:
    X = X_full
else:
    X = X_full[:, :n_expected]
if scaler is not None:
    mean_ = np.asarray(scaler.mean_, dtype=np.float64)
    scale_ = np.asarray(scaler.scale_, dtype=np.float64)
    X_in = (X - mean_) / scale_
else:
    X_in = X

# Warm up
_ = rf.predict_proba(X_in[:1])

lat_ms = []
preds = []
for i in range(n_iter):
    row = X_in[i % len(X_in) : (i % len(X_in)) + 1]
    t1 = time.perf_counter()
    p = rf.predict_proba(row)[0]
    lat_ms.append((time.perf_counter() - t1) * 1000.0)
    if i < len(X_in):
        preds.append(classes[int(np.argmax(p))])

print(json.dumps({
    "file": os.path.basename(model_path),
    "size_kb": round(os.path.getsize(model_path) / 1024.0, 1),
    "model_type": type(rf).__name__,
    "n_features_in": n_expected,
    "n_estimators": int(getattr(rf, "n_estimators", 0)),
    "classes": classes,
    "load_ms": round(load_ms, 1),
    "infer_median_ms": round(float(np.median(lat_ms)), 3),
    "infer_p95_ms": round(float(np.percentile(lat_ms, 95)), 3),
    "rss_delta_mb": round(rss_after - rss_before, 2),
    "rss_after_mb": round(rss_after, 2),
    "private_after_mb": round(priv_after, 2),
    "preds": preds,
}))
"""


def run_model_subprocess(model_filename, n_iter=150):
    path = os.path.join(MODELS_DIR, model_filename)
    if not os.path.exists(path):
        return {"file": model_filename, "error": "missing"}
    proc = subprocess.run(
        [sys.executable, "-c", WORKER_CODE, path, str(n_iter)],
        capture_output=True,
        text=True,
        timeout=60,
        check=True,
    )
    return json.loads(proc.stdout.strip())


def main():
    r2 = run_model_subprocess("posture_model_v2.pkl")
    r3 = run_model_subprocess("posture_model_v3.pkl")
    agreement = None
    if "preds" in r2 and "preds" in r3 and len(r2["preds"]) == len(r3["preds"]):
        same = sum(1 for a, b in zip(r2["preds"], r3["preds"]) if a == b)
        agreement = round(100.0 * same / max(1, len(r2["preds"])), 1)
    r2.pop("preds", None)
    r3.pop("preds", None)
    print(json.dumps({
        "v2": r2,
        "v3": r3,
        "synthetic_prediction_agreement_pct": agreement,
        "note": "Synthetic vectors only (not ground-truth webcam accuracy). Keep v3 active until offline labeled evaluation is run.",
    }, indent=2))


if __name__ == "__main__":
    main()
