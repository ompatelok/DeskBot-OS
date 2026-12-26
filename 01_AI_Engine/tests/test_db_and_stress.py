import os
import sys
import tempfile
import threading
import time
import tracemalloc
import unittest

import numpy as np

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if AI_DIR not in sys.path:
    sys.path.insert(0, AI_DIR)

import deskbot_hud as hud


class FakeCamera:
    """Deterministic fake camera simulating frames, drops, and reconnect."""

    def __init__(self, fail_after=None):
        self._opened = True
        self._count = 0
        self._fail_after = fail_after
        self._frame = np.full((480, 640, 3), 64, dtype=np.uint8)

    def isOpened(self):
        return self._opened

    def read(self):
        if not self._opened:
            return False, None
        self._count += 1
        if self._fail_after is not None and self._count > self._fail_after:
            return False, None
        time.sleep(0.002)
        return True, self._frame

    def set(self, prop, val):
        return True

    def get(self, prop):
        return 640

    def release(self):
        self._opened = False


class TestDbAndStress(unittest.TestCase):
    def test_db_wal_indexes_async_writer_and_puback_sync(self):
        with tempfile.TemporaryDirectory() as td:
            db_path = os.path.join(td, "test_deskbot.db")
            conn = hud.init_db(db_path)
            try:
                jmode = conn.execute("PRAGMA journal_mode").fetchone()[0].lower()
                sync_mode = conn.execute("PRAGMA synchronous").fetchone()[0]
                self.assertEqual(jmode, "wal")
                self.assertEqual(sync_mode, 1)  # NORMAL

                indexes = {
                    row[0]
                    for row in conn.execute("SELECT name FROM sqlite_master WHERE type='index'").fetchall()
                }
                self.assertIn("idx_session_logs_synced_id", indexes)
                self.assertIn("idx_session_logs_timestamp", indexes)

                lock = threading.Lock()
                writer = hud.AsyncDbWriter(conn, lock, batch_size=20, flush_interval_sec=0.1)
                writer.start()

                for i in range(120):
                    self.assertTrue(writer.enqueue("Om Kasvala", "Good Posture" if i % 2 == 0 else "Slouching"))
                t0 = time.monotonic()
                writer.stop(timeout=2.0)
                self.assertLess(time.monotonic() - t0, 2.0)

                total = conn.execute("SELECT COUNT(*) FROM session_logs").fetchone()[0]
                unsynced = conn.execute("SELECT COUNT(*) FROM session_logs WHERE synced_to_cloud = 0").fetchone()[0]
                self.assertEqual(total, 120)
                self.assertEqual(unsynced, 120)

                # Simulate PUBACK marking only first 10 rows
                orig_conn, orig_lock = hud.db_conn, hud.db_lock
                try:
                    hud.db_conn, hud.db_lock = conn, lock
                    hud.acked_row_ids_queue.put(list(range(1, 11)))
                    hud.flush_acked_rows_on_main_thread()
                finally:
                    hud.db_conn, hud.db_lock = orig_conn, orig_lock

                synced = conn.execute("SELECT COUNT(*) FROM session_logs WHERE synced_to_cloud = 1").fetchone()[0]
                still_unsynced = conn.execute("SELECT COUNT(*) FROM session_logs WHERE synced_to_cloud = 0").fetchone()[0]
                self.assertEqual(synced, 10)
                self.assertEqual(still_unsynced, 110)
            finally:
                conn.close()

    def test_camera_reconnect_and_fast_teardown(self):
        opened_count = {"n": 0}

        def fake_opener(idx, w, h):
            opened_count["n"] += 1
            return FakeCamera(fail_after=None)

        worker = hud.LatestFrameCapture(opener=fake_opener, max_consecutive_fail=2)
        worker.start(initial_cap=FakeCamera(fail_after=3))

        # Wait until initial frames arrive, then drop occurs, then reconnect succeeds
        deadline = time.monotonic() + 3.0
        saw_reconnecting = False
        reconnected = False
        last_seq = -1
        while time.monotonic() < deadline:
            frame, seq, rec = worker.get_latest(last_seq)
            if frame is not None:
                last_seq = seq
                if saw_reconnecting:
                    reconnected = True
                    break
            if rec:
                saw_reconnecting = True
            time.sleep(0.02)

        t0 = time.monotonic()
        worker.stop(timeout=2.0)
        teardown_sec = time.monotonic() - t0

        self.assertTrue(saw_reconnecting, "Expected capture worker to enter reconnecting state on camera drop")
        self.assertTrue(reconnected, "Expected capture worker to recover after fake camera returned")
        self.assertGreaterEqual(opened_count["n"], 1)
        self.assertLess(teardown_sec, 2.0)

    def test_hud_render_soak_and_memory_stability(self):
        renderer = hud.DeskBotHudRenderer()
        canvas = np.empty((hud.CAM_H, hud.CANVAS_W, 3), dtype=np.uint8)
        fit_buf = np.empty((hud.CAM_H, hud.CAM_W, 3), dtype=np.uint8)
        raw_frame = np.full((480, 640, 3), 30, dtype=np.uint8)

        tracemalloc.start()
        snap1 = None
        for i in range(400):
            panel, _, _, _, _ = hud.fit_aspect_preserving(raw_frame, hud.CAM_W, hud.CAM_H, hud.TOKENS["bg"], out_buf=fit_buf)
            canvas[:, : hud.CAM_W] = panel
            renderer.render(
                canvas,
                {
                    "operator": "Om Kasvala",
                    "bg_mode": "ECO_BG" if i % 2 else "BALANCED",
                    "final_state": "Camera Reconnecting" if i % 5 == 0 else "Good Posture",
                    "focus": 95,
                    "paused": (i % 7 == 0),
                    "cam_reconnecting": (i % 5 == 0),
                    "slouch_delay": 5,
                    "drowsy_delay": 3,
                    "phone_delay": 10,
                    "slouch_acc": 1.2,
                    "drowsy_acc": 0.4,
                    "phone_acc": 0.0,
                    "slouch_ratio": 0.48,
                    "aws_connected": (i % 3 == 0),
                    "pub_accepted": i,
                    "pub_acked": i // 2,
                    "batches_pending": 0,
                    "in_flight_batches": 0,
                    "coalesced": 0,
                    "fps": 30.0,
                    "smoothed_landmarks": {0: [320, 140], 11: [260, 260], 12: [380, 260]},
                    "smoothed_bbox": [100, 100, 80, 140],
                    "bbox_conf": 0.72,
                },
            )
            if i == 100:
                snap1 = tracemalloc.take_snapshot()
        snap2 = tracemalloc.take_snapshot()
        tracemalloc.stop()

        diff = snap2.compare_to(snap1, "lineno")
        total_growth_kb = sum(stat.size_diff for stat in diff if stat.size_diff > 0) / 1024.0
        self.assertLess(total_growth_kb, 512.0, f"Unexpected memory growth during HUD render soak: {total_growth_kb:.1f} KB")


if __name__ == "__main__":
    unittest.main()
