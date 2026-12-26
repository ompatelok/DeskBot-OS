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

    def test_frame_fingerprint_distinguishes_motion_and_static(self):
        f1 = np.full((120, 160, 3), 50, dtype=np.uint8)
        f2 = f1.copy()
        f3 = f1.copy()
        f3[32, 32, 0] = 200
        self.assertEqual(hud.compute_frame_fingerprint(f1), hud.compute_frame_fingerprint(f2))
        self.assertNotEqual(hud.compute_frame_fingerprint(f1), hud.compute_frame_fingerprint(f3))
        self.assertIsNone(hud.compute_frame_fingerprint(None))

    def test_frozen_frame_triggers_reconnect_and_recovers(self):
        class LiveMotionCamera:
            def __init__(self):
                self._opened = True
                self._n = 0

            def isOpened(self):
                return self._opened

            def read(self):
                self._n += 1
                time.sleep(0.01)
                return True, np.full((120, 160, 3), self._n % 250, dtype=np.uint8)

            def release(self):
                self._opened = False

        class FrozenCamera:
            def __init__(self):
                self._opened = True
                self._frame = np.full((120, 160, 3), 77, dtype=np.uint8)

            def isOpened(self):
                return self._opened

            def read(self):
                time.sleep(0.02)
                return True, self._frame

            def release(self):
                self._opened = False

        reopened = {"n": 0}

        def opener(idx, w, h):
            reopened["n"] += 1
            return LiveMotionCamera()

        worker = hud.LatestFrameCapture(
            opener=opener,
            frozen_timeout_sec=0.25,
            frozen_min_frames=5,
        )
        worker.start(initial_cap=FrozenCamera())

        deadline = time.monotonic() + 3.0
        saw_frozen = False
        recovered = False
        last_seq = -1
        while time.monotonic() < deadline:
            frame, seq, rec = worker.get_latest(last_seq)
            if frame is not None:
                last_seq = seq
                if saw_frozen and not rec:
                    recovered = True
                    break
            if rec and worker.get_reconnect_reason() == "frozen_frame":
                saw_frozen = True
            time.sleep(0.02)

        t0 = time.monotonic()
        worker.stop(timeout=2.0)
        self.assertLess(time.monotonic() - t0, 2.0)
        self.assertTrue(saw_frozen, "Expected frozen frame to trigger reconnect")
        self.assertGreaterEqual(worker.frozen_triggers, 1)
        self.assertGreaterEqual(reopened["n"], 1)
        self.assertTrue(recovered, "Expected capture worker to recover on live camera")

    def test_explicit_resume_reconnect_request(self):
        reopened = {"n": 0}

        def opener(idx, w, h):
            reopened["n"] += 1
            return FakeCamera(fail_after=None)

        worker = hud.LatestFrameCapture(opener=opener)
        worker.start(initial_cap=FakeCamera(fail_after=None))
        time.sleep(0.05)
        worker.request_reconnect("system_resume")

        deadline = time.monotonic() + 2.5
        while time.monotonic() < deadline and reopened["n"] < 1:
            time.sleep(0.02)
        worker.stop(timeout=2.0)
        self.assertGreaterEqual(reopened["n"], 1)

    def test_single_instance_guard_blocks_duplicate_and_allows_bypass(self):
        if os.name != "nt":
            self.skipTest("Windows named mutex test")
        old_env = os.environ.pop(hud.SingleInstanceGuard.BYPASS_ENV, None)
        name = f"Local\\DeskBot_TestMutex_{os.getpid()}_{time.monotonic_ns()}"
        g1 = hud.SingleInstanceGuard(name=name)
        g2 = hud.SingleInstanceGuard(name=name)
        g_bypass = hud.SingleInstanceGuard(name=name)
        try:
            self.assertTrue(g1.acquire())
            self.assertFalse(g2.acquire())
            os.environ[hud.SingleInstanceGuard.BYPASS_ENV] = "1"
            self.assertTrue(g_bypass.acquire())
            os.environ.pop(hud.SingleInstanceGuard.BYPASS_ENV, None)
            g1.release()
            self.assertTrue(g2.acquire())
        finally:
            g_bypass.release()
            g2.release()
            g1.release()
            if old_env is not None:
                os.environ[hud.SingleInstanceGuard.BYPASS_ENV] = old_env
            else:
                os.environ.pop(hud.SingleInstanceGuard.BYPASS_ENV, None)

    def test_db_writer_surfaces_errors_and_hud_renders_indicator(self):
        class BrokenConn:
            def cursor(self):
                raise RuntimeError("disk_io_error")

            def commit(self):
                pass

        writer = hud.AsyncDbWriter(BrokenConn(), threading.Lock(), batch_size=2, flush_interval_sec=0.05)
        writer.start()
        writer.enqueue("Om Kasvala", "Good Posture")
        writer.enqueue("Om Kasvala", "Slouching")
        writer.flush(timeout=1.5)
        writer.stop(timeout=1.5)

        self.assertGreater(writer.failed_commits, 0)
        self.assertIn("disk_io_error", writer.last_error)
        self.assertTrue(writer.has_error)

        # Confirm HUD renders DB ERROR pill cleanly without throwing
        renderer = hud.DeskBotHudRenderer()
        canvas = np.zeros((hud.CAM_H, hud.CANVAS_W, 3), dtype=np.uint8)
        renderer.render(
            canvas,
            {
                "operator": "Om Kasvala",
                "bg_mode": "BALANCED",
                "final_state": "Good Posture",
                "focus": 90,
                "paused": False,
                "cam_reconnecting": False,
                "slouch_delay": 5,
                "drowsy_delay": 3,
                "phone_delay": 10,
                "slouch_acc": 0.0,
                "drowsy_acc": 0.0,
                "phone_acc": 0.0,
                "face_status": "ACTIVE",
                "phone_status": "ACTIVE",
                "slouch_ratio": 0.50,
                "aws_connected": False,
                "last_aws_ok_mono": 0.0,
                "last_udp_ok_mono": time.monotonic(),
                "db_error": True,
                "pub_accepted": 0,
                "pub_acked": 0,
                "batches_pending": 0,
                "in_flight_batches": 0,
                "coalesced": 0,
                "fps": 30.0,
            },
        )


if __name__ == "__main__":
    unittest.main()
