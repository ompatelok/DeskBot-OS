import json
import os
import random
import sys
import tempfile
import unittest
from collections import deque

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if AI_DIR not in sys.path:
    sys.path.insert(0, AI_DIR)

import deskbot_hud as hud


class TestStateAndConfig(unittest.TestCase):
    def test_resolve_final_state_priority_and_thresholds(self):
        hist_good = deque(["Good Posture"] * 10, maxlen=15)
        self.assertEqual(hud.resolve_final_state(hist_good, 0, 0, 0, 10, 3, 5), "Good Posture")
        self.assertEqual(hud.resolve_final_state(hist_good, 0, 0, 4.9, 10, 3, 5), "Good Posture")
        self.assertEqual(hud.resolve_final_state(hist_good, 0, 0, 5.0, 10, 3, 5), "Slouching")
        self.assertEqual(hud.resolve_final_state(hist_good, 0, 3.0, 6.0, 10, 3, 5), "Drowsy / Sleeping")
        self.assertEqual(hud.resolve_final_state(hist_good, 10.0, 5.0, 6.0, 10, 3, 5), "Phone Distraction")

        hist_away = deque(["Not At Desk"] * 6 + ["Slouching"] * 2, maxlen=15)
        self.assertEqual(hud.resolve_final_state(hist_away, 20.0, 10.0, 10.0, 10, 3, 5), "Not At Desk")

        self.assertEqual(hud.resolve_final_state(deque(), 20.0, 10.0, 10.0, 10, 3, 5), "Good Posture")

    def test_compute_focus_score_and_clamping(self):
        self.assertEqual(hud.compute_focus_score(0, 0, 0), 100)
        self.assertEqual(hud.compute_focus_score(5, 2, 1), 100 - (10 + 6 + 5))
        self.assertEqual(hud.compute_focus_score(50, 50, 50), 0)

    def test_config_create_merge_and_corrupt_recovery(self):
        with tempfile.TemporaryDirectory() as td:
            cfg_path = os.path.join(td, "deskbot_config.json")
            certs = os.path.join(td, "certs")
            models = os.path.join(td, "models")

            # Create default
            cfg = hud.load_or_create_config(cfg_path, certs, models)
            self.assertTrue(os.path.exists(cfg_path))
            self.assertEqual(cfg["network"]["udp_port"], 4210)
            self.assertEqual(cfg["aws"]["port"], 8883)

            # Partial config with bad values + custom key preserved
            with open(cfg_path, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "custom_keep": "yes",
                        "ai_delays": {"slouch_delay": -4, "drowsy_delay": "bad"},
                        "network": {"udp_port": 99999, "cloud_heartbeat_sec": -1, "score_delta_threshold": 0},
                        "aws": {"port": "oops"},
                    },
                    f,
                )
            cfg2 = hud.load_or_create_config(cfg_path, certs, models)
            self.assertEqual(cfg2["custom_keep"], "yes")
            self.assertEqual(cfg2["ai_delays"]["slouch_delay"], 1)
            self.assertEqual(cfg2["ai_delays"]["drowsy_delay"], 3)
            self.assertEqual(cfg2["ai_delays"]["phone_delay"], 10)
            self.assertEqual(cfg2["network"]["udp_port"], 4210)
            self.assertEqual(cfg2["network"]["cloud_heartbeat_sec"], 30.0)
            self.assertEqual(cfg2["network"]["score_delta_threshold"], 5)
            self.assertEqual(cfg2["aws"]["port"], 8883)

            # Corrupt JSON falls back cleanly without crashing
            with open(cfg_path, "w", encoding="utf-8") as f:
                f.write("{corrupt json!!!")
            cfg3 = hud.load_or_create_config(cfg_path, certs, models)
            self.assertEqual(cfg3["device_id"], hud.DEFAULT_CONFIG["device_id"])

            # Non-dict JSON falls back cleanly
            with open(cfg_path, "w", encoding="utf-8") as f:
                f.write("[1,2,3]")
            cfg4 = hud.load_or_create_config(cfg_path, certs, models)
            self.assertIsInstance(cfg4, dict)

    def test_validate_ai_delays_update(self):
        cur = {"slouch_delay": 5, "drowsy_delay": 3, "phone_delay": 10}
        ok = hud.validate_ai_delays_update(
            {"device": "DeskBot_Unit_01", "ai_delays": {"slouch_delay": 8, "phone_delay": 15}},
            "DeskBot_Unit_01",
            cur,
        )
        self.assertEqual(ok, {"slouch_delay": 8, "drowsy_delay": 3, "phone_delay": 15})

        bad_cases = [
            "not-a-dict",
            {"device": "Wrong_Device", "ai_delays": {"slouch_delay": 5}},
            {"device": "DeskBot_Unit_01", "ai_delays": {"unknown_key": 5}},
            {"device": "DeskBot_Unit_01", "ai_delays": {"slouch_delay": 0}},
            {"device": "DeskBot_Unit_01", "ai_delays": {"slouch_delay": 301}},
            {"device": "DeskBot_Unit_01", "ai_delays": {"slouch_delay": True}},
        ]
        for payload in bad_cases:
            with self.assertRaises(ValueError):
                hud.validate_ai_delays_update(payload, "DeskBot_Unit_01", cur)

    def test_compute_backoff_sec_bounds(self):
        rng = random.Random(123)
        b0 = hud.compute_backoff_sec(0, base_sec=1.0, max_sec=16.0, jitter_frac=0.0, rng=rng)
        b3 = hud.compute_backoff_sec(3, base_sec=1.0, max_sec=16.0, jitter_frac=0.0, rng=rng)
        b10 = hud.compute_backoff_sec(10, base_sec=1.0, max_sec=16.0, jitter_frac=0.0, rng=rng)
        self.assertEqual(b0, 1.0)
        self.assertEqual(b3, 8.0)
        self.assertEqual(b10, 16.0)
        bj = hud.compute_backoff_sec(2, base_sec=2.0, max_sec=30.0, jitter_frac=0.2, rng=rng)
        self.assertGreaterEqual(bj, 8.0 * 0.8)
        self.assertLessEqual(bj, 8.0 * 1.2)

    def test_demand_gate_hysteresis_and_pause(self):
        gate = hud.DemandGate(absent_enter_sec=2.0, absent_min_history=6, present_exit_frames=2, present_exit_sec=0.15)
        # Active when pose present
        self.assertTrue(gate.update(paused=False, pose_present=True, not_at_desk_count=0, now_mono=1.0))
        self.assertFalse(gate.is_gated)

        # Brief head turn / insufficient history must NOT gate
        self.assertTrue(gate.update(paused=False, pose_present=False, not_at_desk_count=3, now_mono=1.5))
        self.assertTrue(gate.update(paused=False, pose_present=False, not_at_desk_count=6, now_mono=2.5))
        self.assertFalse(gate.is_gated)

        # Sustained Not At Desk (>= 6 history and >= 2.0s continuous absence) activates gate
        self.assertFalse(gate.update(paused=False, pose_present=False, not_at_desk_count=6, now_mono=3.6))
        self.assertTrue(gate.is_gated)

        # Single-frame pose flicker must NOT exit gate
        self.assertFalse(gate.update(paused=False, pose_present=True, not_at_desk_count=5, now_mono=4.0))
        self.assertTrue(gate.is_gated)

        # Second consecutive pose frame after >= 0.15s exits gate cleanly
        self.assertTrue(gate.update(paused=False, pose_present=True, not_at_desk_count=4, now_mono=4.2))
        self.assertFalse(gate.is_gated)

        # Pause gates immediately
        self.assertFalse(gate.update(paused=True, pose_present=True, not_at_desk_count=0, now_mono=5.0))
        self.assertTrue(gate.is_gated)


if __name__ == "__main__":
    unittest.main()
