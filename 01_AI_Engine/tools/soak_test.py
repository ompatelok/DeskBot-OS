"""Repeatable DeskBot OS desktop soak test (default 60s smoke; pass --minutes 60 for full soak).

Exercises LatestFrameCapture, DemandGate, AsyncDbWriter (isolated temp SQLite DB),
calculate_geometric_features, calculate_ear, DeskBotHudRenderer, and mocked MQTT queues
across normal, PAUSED, Not At Desk, frozen-frame, and reconnect cycles.

NEVER touches production deskbot_local.db, deskbot_config.json, certs/, or firmware.
"""

import argparse
import csv
import json
import os
import sqlite3
import sys
import tempfile
import threading
import time
from collections import deque
from types import SimpleNamespace

import numpy as np

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if AI_DIR not in sys.path:
    sys.path.insert(0, AI_DIR)

import deskbot_hud as hud


def get_process_memory_mb():
    """Returns (rss_mb, private_mb) using Win32 GetProcessMemoryInfo (no extra dependencies)."""
    rss_mb = -1.0
    private_mb = -1.0
    if os.name == "nt":
        try:
            import ctypes
            from ctypes import wintypes

            class PROCESS_MEMORY_COUNTERS_EX(ctypes.Structure):
                _fields_ = [
                    ("cb", wintypes.DWORD),
                    ("PageFaultCount", wintypes.DWORD),
                    ("PeakWorkingSetSize", ctypes.c_size_t),
                    ("WorkingSetSize", ctypes.c_size_t),
                    ("QuotaPeakPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t),
                    ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                    ("PagefileUsage", ctypes.c_size_t),
                    ("PeakPagefileUsage", ctypes.c_size_t),
                    ("PrivateUsage", ctypes.c_size_t),
                ]

            pmc = PROCESS_MEMORY_COUNTERS_EX()
            pmc.cb = ctypes.sizeof(pmc)
            kernel32 = ctypes.WinDLL("kernel32")
            psapi = ctypes.WinDLL("psapi")
            kernel32.GetCurrentProcess.restype = wintypes.HANDLE
            psapi.GetProcessMemoryInfo.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD]
            psapi.GetProcessMemoryInfo.restype = wintypes.BOOL
            handle = kernel32.GetCurrentProcess()
            if psapi.GetProcessMemoryInfo(handle, ctypes.byref(pmc), pmc.cb):
                rss_mb = pmc.WorkingSetSize / (1024.0 * 1024.0)
                private_mb = pmc.PrivateUsage / (1024.0 * 1024.0)
        except Exception:
            pass
    return rss_mb, private_mb


class SoakFakeCamera:
    """Synthetic camera supporting live motion, brief drops, and frozen-frame intervals."""

    def __init__(self, frame_w=640, frame_h=480):
        self._opened = True
        self._tick = 0
        self._base = np.full((frame_h, frame_w, 3), 40, dtype=np.uint8)
        self._freeze = False

    def set_freeze(self, flag):
        self._freeze = bool(flag)

    def isOpened(self):
        return self._opened

    def read(self):
        if not self._opened:
            return False, None
        if not self._freeze:
            self._tick = (self._tick + 1) % 250
            self._base[20:60, 20:60, 0] = self._tick
        time.sleep(0.015)
        return True, self._base

    def release(self):
        self._opened = False


def make_pose_lms(offset=0.0):
    lms = [SimpleNamespace(x=0.5, y=0.5, visibility=0.95) for _ in range(33)]
    lms[0] = SimpleNamespace(x=0.50 + offset, y=0.25, visibility=0.99)
    lms[1] = SimpleNamespace(x=0.49 + offset, y=0.23, visibility=0.99)
    lms[2] = SimpleNamespace(x=0.51 + offset, y=0.23, visibility=0.99)
    lms[11] = SimpleNamespace(x=0.38, y=0.45, visibility=0.99)
    lms[12] = SimpleNamespace(x=0.62, y=0.45, visibility=0.99)
    return lms


def make_eye_lms():
    lms = [SimpleNamespace(x=0.5, y=0.5) for _ in range(478)]
    for (i0, i1, i2, i3, i4, i5), cx in (
        ((33, 160, 158, 133, 153, 144), 0.40),
        ((362, 385, 387, 263, 373, 380), 0.60),
    ):
        lms[i0] = SimpleNamespace(x=cx - 0.02, y=0.30)
        lms[i3] = SimpleNamespace(x=cx + 0.02, y=0.30)
        lms[i1] = SimpleNamespace(x=cx - 0.01, y=0.29)
        lms[i2] = SimpleNamespace(x=cx + 0.01, y=0.29)
        lms[i5] = SimpleNamespace(x=cx - 0.01, y=0.31)
        lms[i4] = SimpleNamespace(x=cx + 0.01, y=0.31)
    return lms


def run_soak(duration_sec=60.0, log_interval_sec=5.0, out_dir=None):
    os.environ[hud.SingleInstanceGuard.BYPASS_ENV] = "1"
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)

    with tempfile.TemporaryDirectory() as td:
        db_path = os.path.join(td, "soak_deskbot.db")
        conn = hud.init_db(db_path)
        db_lock = threading.Lock()
        writer = hud.AsyncDbWriter(conn, db_lock, batch_size=25, flush_interval_sec=0.5)
        writer.start()

        fake_cam = SoakFakeCamera()
        cap_worker = hud.LatestFrameCapture(
            opener=lambda idx, w, h: SoakFakeCamera(),
            frozen_timeout_sec=1.0,
            frozen_min_frames=10,
        )
        cap_worker.start(initial_cap=fake_cam)

        renderer = hud.DeskBotHudRenderer()
        canvas = np.empty((hud.CAM_H, hud.CANVAS_W, 3), dtype=np.uint8)
        fit_buf = np.empty((hud.CAM_H, hud.CAM_W, 3), dtype=np.uint8)
        demand_gate = hud.DemandGate()
        pred_history = deque(maxlen=15)
        eye_lms = make_eye_lms()

        start_m = time.monotonic()
        end_m = start_m + float(duration_sec)
        next_log_m = start_m + float(log_interval_sec)
        last_seq = -1
        ticks = 0
        tick_ms_samples = []
        samples = []
        rss_start, priv_start = get_process_memory_mb()

        hud.aws_connected = True
        hud.last_aws_ok_mono = start_m
        hud.last_udp_ok_mono = start_m

        while time.monotonic() < end_m:
            t0 = time.monotonic()
            elapsed = t0 - start_m
            phase_idx = int(elapsed // 6.0) % 5  # Cycles: normal -> paused -> away -> frozen -> reconnect
            paused = phase_idx == 1
            away = phase_idx == 2
            fake_cam.set_freeze(phase_idx == 3)
            if phase_idx == 4 and ticks % 120 == 0:
                cap_worker.request_reconnect("soak_cycle")

            frame, seq, rec = cap_worker.get_latest(last_seq)
            if frame is not None:
                last_seq = seq
                panel, _, _, _, _ = hud.fit_aspect_preserving(
                    frame, hud.CAM_W, hud.CAM_H, hud.TOKENS["bg"], out_buf=fit_buf
                )
                canvas[:, : hud.CAM_W] = panel

            pose_present = not paused and not away and not rec
            if away:
                pred_history.append("Not At Desk")
            elif pose_present:
                feats = hud.calculate_geometric_features(make_pose_lms((ticks % 10) * 0.002))
                pred_history.append(hud.apply_spine_ratio_safeguard("Good Posture", feats[2]))

            run_sec = demand_gate.update(paused, pose_present, pred_history.count("Not At Desk"), t0)
            if run_sec:
                _ = hud.calculate_ear(eye_lms, hud.CAM_W, hud.CAM_H)
                face_status, phone_status = "ACTIVE", "ACTIVE"
            else:
                face_status, phone_status = "UNKNOWN", "UNKNOWN"

            final_state = "Camera Reconnecting" if rec else ("Paused" if paused else hud.resolve_final_state(pred_history, 0, 0, 0, 10, 3, 5))
            if ticks % 15 == 0 and final_state not in ("Not At Desk", "Paused", "Camera Reconnecting"):
                writer.enqueue("Om Kasvala", final_state)

            if ticks % 10 == 0:
                hud.enqueue_live_publish(hud.AWS_LIVE_TOPIC, {"posture": final_state, "focusScore": 95})
                hud.last_aws_ok_mono = t0
                hud.last_udp_ok_mono = t0
                while not hud.live_tx_queue.empty():
                    hud.live_tx_queue.get_nowait()

            renderer.render(
                canvas,
                {
                    "operator": "Om Kasvala",
                    "bg_mode": "ECO_BG" if paused else "BALANCED",
                    "final_state": final_state,
                    "focus": 95,
                    "paused": paused,
                    "cam_reconnecting": rec,
                    "cam_reconnect_reason": cap_worker.get_reconnect_reason() if rec else "",
                    "slouch_delay": 5,
                    "drowsy_delay": 3,
                    "phone_delay": 10,
                    "slouch_acc": 0.0,
                    "drowsy_acc": 0.0,
                    "phone_acc": 0.0,
                    "face_status": face_status,
                    "phone_status": phone_status,
                    "slouch_ratio": 0.52,
                    "aws_connected": True,
                    "last_aws_ok_mono": hud.last_aws_ok_mono,
                    "last_udp_ok_mono": hud.last_udp_ok_mono,
                    "db_error": writer.has_error,
                    "pub_accepted": ticks,
                    "pub_acked": ticks // 2,
                    "batches_pending": hud.batch_tx_queue.qsize(),
                    "in_flight_batches": 0,
                    "coalesced": hud.live_updates_coalesced,
                    "fps": 30.0,
                },
            )
            tick_ms_samples.append((time.monotonic() - t0) * 1000.0)
            ticks += 1

            now_m = time.monotonic()
            if now_m >= next_log_m or now_m >= end_m:
                rss, priv = get_process_memory_mb()
                samples.append({
                    "elapsed_s": round(now_m - start_m, 2),
                    "ticks": ticks,
                    "fps_avg": round(ticks / max(1e-3, now_m - start_m), 1),
                    "tick_ms_p95": round(float(np.percentile(tick_ms_samples[-200:], 95)), 3),
                    "rss_mb": round(rss, 2),
                    "private_mb": round(priv, 2),
                    "db_q": writer._queue.qsize(),
                    "db_written": writer.written_count,
                    "db_failed": writer.failed_commits,
                    "db_dropped": writer.dropped_count,
                    "live_q": hud.live_tx_queue.qsize(),
                    "cam_reconnects": cap_worker.reconnect_attempts,
                    "frozen_triggers": cap_worker.frozen_triggers,
                })
                next_log_m = now_m + float(log_interval_sec)

            time.sleep(0.01)

        t_stop = time.monotonic()
        cap_worker.stop(timeout=2.0)
        writer.stop(timeout=2.0)
        teardown_s = time.monotonic() - t_stop

        db_rows = conn.execute("SELECT COUNT(*) FROM session_logs").fetchone()[0]
        conn.close()
        rss_end, priv_end = get_process_memory_mb()

    summary = {
        "duration_s": round(time.monotonic() - start_m, 2),
        "total_ticks": ticks,
        "avg_fps": round(ticks / max(1e-3, duration_sec), 1),
        "tick_ms_median": round(float(np.median(tick_ms_samples)), 3),
        "tick_ms_p95": round(float(np.percentile(tick_ms_samples, 95)), 3),
        "rss_start_mb": round(rss_start, 2),
        "rss_end_mb": round(rss_end, 2),
        "rss_delta_mb": round(rss_end - rss_start, 2),
        "private_start_mb": round(priv_start, 2),
        "private_end_mb": round(priv_end, 2),
        "private_delta_mb": round(priv_end - priv_start, 2),
        "db_rows_persisted": db_rows,
        "db_failed_commits": writer.failed_commits,
        "db_dropped_rows": writer.dropped_count,
        "cam_reconnect_attempts": cap_worker.reconnect_attempts,
        "cam_frozen_triggers": cap_worker.frozen_triggers,
        "teardown_s": round(teardown_s, 3),
        "teardown_under_2s": teardown_s < 2.0,
    }

    if out_dir:
        csv_path = os.path.join(out_dir, "soak_samples.csv")
        json_path = os.path.join(out_dir, "soak_summary.json")
        if samples:
            with open(csv_path, "w", newline="", encoding="utf-8") as f:
                w = csv.DictWriter(f, fieldnames=list(samples[0].keys()))
                w.writeheader()
                w.writerows(samples)
        with open(json_path, "w", encoding="utf-8") as f:
            json.dump({"summary": summary, "samples": samples}, f, indent=2)

    print(json.dumps(summary, indent=2))
    if not summary["teardown_under_2s"] or summary["db_failed_commits"] > 0:
        sys.exit(1)


def main():
    p = argparse.ArgumentParser(description="DeskBot OS desktop soak test")
    g = p.add_mutually_exclusive_group()
    g.add_argument("--seconds", type=float, default=60.0, help="Duration in seconds (default: 60)")
    g.add_argument("--minutes", type=float, default=None, help="Duration in minutes (e.g. --minutes 60)")
    p.add_argument("--interval", type=float, default=5.0, help="Sample logging interval in seconds")
    p.add_argument("--out-dir", type=str, default=None, help="Optional directory to write CSV/JSON outputs")
    args = p.parse_args()
    duration = args.minutes * 60.0 if args.minutes is not None else args.seconds
    run_soak(duration_sec=duration, log_interval_sec=args.interval, out_dir=args.out_dir)


if __name__ == "__main__":
    main()
