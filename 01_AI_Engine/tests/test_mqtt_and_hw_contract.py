import json
import os
import pathlib
import sys
import tempfile
import unittest

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPO_ROOT = os.path.dirname(AI_DIR)
if AI_DIR not in sys.path:
    sys.path.insert(0, AI_DIR)

import deskbot_hud as hud


class TestMqttAndHardwareContract(unittest.TestCase):
    def setUp(self):
        # Reset transient queues & flags safely
        while not hud.live_tx_queue.empty():
            hud.live_tx_queue.get_nowait()
        while not hud.batch_tx_queue.empty():
            hud.batch_tx_queue.get_nowait()
        while not hud.acked_row_ids_queue.empty():
            hud.acked_row_ids_queue.get_nowait()
        with hud.pending_batch_lock:
            hud.pending_batch_ack.clear()
            hud.early_acked_mids.clear()
            hud._refresh_pending_count_locked()
        hud.aws_connected = False
        hud.live_updates_coalesced = 0
        hud.publish_acked = 0

    def test_contract_matches_readonly_firmware_ino(self):
        ino_path = pathlib.Path(REPO_ROOT) / "02_Hardware_Firmware" / "DeskBot_Final" / "DeskBot_Final.ino"
        if not ino_path.exists():
            self.skipTest("DeskBot_Final.ino not found")
        ino_text = ino_path.read_text(encoding="utf-8", errors="replace")
        self.assertIn('#define T_POSTURE   "deskbot/posture/live"', ino_text)
        self.assertEqual(hud.AWS_LIVE_TOPIC, "deskbot/posture/live")
        self.assertIn("LAN_UDP_PORT  = 4210", ino_text)
        self.assertEqual(hud.UDP_PORT, 4210)
        self.assertIn("char buf[256];", ino_text)
        self.assertLessEqual(hud.MAX_LIVE_PAYLOAD_BYTES, 255)
        self.assertIn('doc["posture"]', ino_text)
        self.assertIn('doc["focusScore"]', ino_text)

    def test_live_payload_schema_and_byte_limit(self):
        raw = hud.encode_live_payload({"posture": "Good Posture", "focusScore": 96})
        self.assertLessEqual(len(raw), hud.MAX_LIVE_PAYLOAD_BYTES)
        decoded = json.loads(raw.decode("utf-8"))
        self.assertEqual(set(decoded.keys()), {"posture", "focusScore"})
        self.assertIsInstance(decoded["posture"], str)
        self.assertIsInstance(decoded["focusScore"], int)

        with self.assertRaises(ValueError):
            hud.encode_live_payload({"posture": "X" * 300, "focusScore": 0})

    def test_offline_enqueue_and_live_coalescing(self):
        hud.aws_connected = False
        self.assertFalse(hud.enqueue_live_publish(hud.AWS_LIVE_TOPIC, {"posture": "Good Posture", "focusScore": 100}))
        self.assertFalse(hud.enqueue_batch_publish(hud.AWS_SYNC_TOPIC, {"records": []}, [1, 2]))

        hud.aws_connected = True
        for i in range(15):
            ok = hud.enqueue_live_publish(hud.AWS_LIVE_TOPIC, {"posture": "Slouching", "focusScore": 100 - i})
            self.assertTrue(ok)
        self.assertEqual(hud.live_tx_queue.qsize(), 8)
        self.assertEqual(hud.live_updates_coalesced, 7)

    def test_puback_normal_and_early_ack_paths(self):
        # Normal: register mid first, then PUBACK arrives
        with hud.pending_batch_lock:
            hud.pending_batch_ack[101] = [1, 2, 3]
            hud._refresh_pending_count_locked()
        self.assertEqual(hud.historical_batches_pending, 1)
        hud._on_puback(101)
        self.assertEqual(hud.historical_batches_pending, 0)
        self.assertEqual(hud.publish_acked, 1)
        self.assertEqual(hud.acked_row_ids_queue.get_nowait(), [1, 2, 3])

        # Early ack: PUBACK arrives before register
        hud._on_puback(202)
        with hud.pending_batch_lock:
            self.assertIn(202, hud.early_acked_mids)
        self.assertTrue(hud.acked_row_ids_queue.empty())

    def test_hud_self_updater_security_and_rollback(self):
        with self.assertRaises(ValueError):
            hud.HudSelfUpdater.stage_update("4.0.0", "http://insecure.example.com/hud.bin")

        orig_versions = hud.VERSIONS_DIR
        try:
            with tempfile.TemporaryDirectory() as td:
                hud.VERSIONS_DIR = td
                os.makedirs(os.path.join(td, "3.8.0"), exist_ok=True)
                os.makedirs(os.path.join(td, "3.9.0"), exist_ok=True)
                hud.HudSelfUpdater.record_active_version("3.8.0")
                hud.HudSelfUpdater.record_active_version("3.9.0")
                rolled = hud.HudSelfUpdater.rollback_to_previous()
                self.assertEqual(rolled, "3.8.0")
        finally:
            hud.VERSIONS_DIR = orig_versions

    def test_bounded_queues_and_no_silent_drop(self):
        self.assertGreater(hud.batch_tx_queue.maxsize, 0)
        self.assertGreater(hud.acked_row_ids_queue.maxsize, 0)
        self.assertGreater(hud.ai_delay_update_queue.maxsize, 0)

        hud.aws_connected = True
        for i in range(hud.batch_tx_queue.maxsize):
            self.assertTrue(hud.enqueue_batch_publish(hud.AWS_SYNC_TOPIC, {"records": [i]}, [i]))
        self.assertFalse(hud.enqueue_batch_publish(hud.AWS_SYNC_TOPIC, {"records": ["overflow"]}, [999]))

    def test_independent_lan_and_aws_link_health(self):
        now_m = 100.0
        self.assertEqual(hud.compute_link_health(False, 0.0, 95.0, now_m), (True, "OFF"))
        self.assertEqual(hud.compute_link_health(True, 90.0, 50.0, now_m), (False, "LIVE"))
        self.assertEqual(hud.compute_link_health(True, 10.0, 98.0, now_m), (True, "WAIT"))
        self.assertEqual(hud.compute_link_health(False, 0.0, 0.0, now_m), (False, "OFF"))


if __name__ == "__main__":
    unittest.main()
