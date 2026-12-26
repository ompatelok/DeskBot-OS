import math
import os
import sys
import unittest
from types import SimpleNamespace

import joblib
import numpy as np

AI_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if AI_DIR not in sys.path:
    sys.path.insert(0, AI_DIR)

import deskbot_hud as hud


def _make_pose_landmarks(nose=(0.5, 0.25), sl=(0.38, 0.45), sr=(0.62, 0.45)):
    lms = [SimpleNamespace(x=0.5, y=0.5, visibility=0.95) for _ in range(33)]
    lms[0] = SimpleNamespace(x=nose[0], y=nose[1], visibility=0.99)
    lms[1] = SimpleNamespace(x=nose[0] - 0.01, y=nose[1] - 0.02, visibility=0.99)
    lms[2] = SimpleNamespace(x=nose[0] + 0.01, y=nose[1] - 0.02, visibility=0.99)
    lms[11] = SimpleNamespace(x=sl[0], y=sl[1], visibility=0.99)
    lms[12] = SimpleNamespace(x=sr[0], y=sr[1], visibility=0.99)
    return lms


def _orig_geo(lm_list):
    nose = np.array([lm_list[0].x, lm_list[0].y])
    sl = np.array([lm_list[11].x, lm_list[11].y])
    sr = np.array([lm_list[12].x, lm_list[12].y])
    sw = np.linalg.norm(sl - sr)
    mid = (sl + sr) / 2.0
    nl = np.linalg.norm(nose - mid)
    ratio = nl / (sw + 1e-6)
    ang = np.degrees(np.arctan2(sr[1] - sl[1], sr[0] - sl[0]))
    return [
        sw, nl, ratio, ang,
        lm_list[0].x, lm_list[0].y, lm_list[1].x, lm_list[1].y,
        lm_list[2].x, lm_list[2].y, lm_list[11].x, lm_list[11].y,
        lm_list[12].x, lm_list[12].y,
    ]


def _make_eye_landmarks(open_frac=0.30):
    lms = [SimpleNamespace(x=0.5, y=0.5) for _ in range(478)]
    for (i0, i1, i2, i3, i4, i5), cx in (
        ((33, 160, 158, 133, 153, 144), 0.40),
        ((362, 385, 387, 263, 373, 380), 0.60),
    ):
        lms[i0] = SimpleNamespace(x=cx - 0.02, y=0.30)
        lms[i3] = SimpleNamespace(x=cx + 0.02, y=0.30)
        dy = 0.02 * open_frac
        lms[i1] = SimpleNamespace(x=cx - 0.01, y=0.30 - dy)
        lms[i2] = SimpleNamespace(x=cx + 0.01, y=0.30 - dy)
        lms[i5] = SimpleNamespace(x=cx - 0.01, y=0.30 + dy)
        lms[i4] = SimpleNamespace(x=cx + 0.01, y=0.30 + dy)
    return lms


def _orig_ear(face_landmarks_list, w, h):
    def get_pt(idx):
        return np.array([face_landmarks_list[idx].x * w, face_landmarks_list[idx].y * h])

    def eye_ratio(eye_pts):
        p = [get_pt(i) for i in eye_pts]
        vert = np.linalg.norm(p[1] - p[5]) + np.linalg.norm(p[2] - p[4])
        horz = np.linalg.norm(p[0] - p[3])
        return vert / (2.0 * horz + 1e-6)

    return (eye_ratio([33, 160, 158, 133, 153, 144]) + eye_ratio([362, 385, 387, 263, 373, 380])) / 2.0


class TestGeometryAndML(unittest.TestCase):
    def test_import_has_no_runtime_side_effects(self):
        self.assertIsNone(hud.root)
        self.assertIsNone(hud.db_conn)
        self.assertIsNone(hud.udp_sock)
        self.assertIsNone(hud.mqtt_client)

    def test_geometric_features_exact_parity(self):
        cases = [
            _make_pose_landmarks((0.50, 0.25), (0.38, 0.45), (0.62, 0.45)),  # upright
            _make_pose_landmarks((0.50, 0.40), (0.35, 0.45), (0.65, 0.45)),  # slouching
            _make_pose_landmarks((0.52, 0.28), (0.36, 0.48), (0.64, 0.41)),  # tilted
            _make_pose_landmarks((0.50, 0.40), (0.50, 0.40), (0.50, 0.40)),  # degenerate zero
        ]
        for lms in cases:
            expected = _orig_geo(lms)
            actual = hud.calculate_geometric_features(lms)
            self.assertEqual(len(actual), 14)
            for a, b in zip(expected, actual):
                self.assertAlmostEqual(a, b, places=12)

    def test_ear_exact_parity_and_threshold(self):
        open_lms = _make_eye_landmarks(0.65)
        closed_lms = _make_eye_landmarks(0.15)
        zero_lms = [SimpleNamespace(x=0.5, y=0.5) for _ in range(478)]
        for lms in (open_lms, closed_lms, zero_lms):
            self.assertAlmostEqual(_orig_ear(lms, 640, 540), hud.calculate_ear(lms, 640, 540), places=12)
        self.assertGreater(hud.calculate_ear(open_lms, 640, 540), 0.22)
        self.assertLess(hud.calculate_ear(closed_lms, 640, 540), 0.22)

    def test_spine_ratio_safeguard(self):
        self.assertEqual(hud.apply_spine_ratio_safeguard("Slouching", 0.43), "Good Posture")
        self.assertEqual(hud.apply_spine_ratio_safeguard("Slouching", 0.42), "Slouching")
        self.assertEqual(hud.apply_spine_ratio_safeguard("Slouching", 0.30), "Slouching")
        self.assertEqual(hud.apply_spine_ratio_safeguard("Slouching", float("nan")), "Slouching")
        self.assertEqual(hud.apply_spine_ratio_safeguard("Good Posture", 0.10), "Good Posture")
        self.assertEqual(hud.apply_spine_ratio_safeguard("Not At Desk", 0.90), "Not At Desk")

    def test_validate_rf_bundle_rejects_bad_inputs(self):
        with self.assertRaises(ValueError):
            hud.validate_rf_bundle({})
        with self.assertRaises(ValueError):
            hud.validate_rf_bundle({"model": object(), "scaler": object()})

        class BadScaler:
            n_features_in_ = 10

            def transform(self, x):
                return x

        class DummyModel:
            def predict_proba(self, x):
                return np.array([[1.0]])

        with self.assertRaises(ValueError):
            hud.validate_rf_bundle({"model": DummyModel(), "scaler": BadScaler()})

    def test_fast_scaler_and_rf_model_parity(self):
        pkl_path = os.path.join(AI_DIR, "models", "posture_model_v3.pkl")
        if not os.path.exists(pkl_path):
            self.skipTest("posture_model_v3.pkl not present")
        bundle = joblib.load(pkl_path)
        rf_model, scaler = hud.validate_rf_bundle(bundle)
        fast_scaler = hud.FastPostureScaler(scaler)

        rng = np.random.default_rng(42)
        for _ in range(20):
            nose = (float(rng.uniform(0.3, 0.7)), float(rng.uniform(0.15, 0.50)))
            sl = (float(rng.uniform(0.25, 0.45)), float(rng.uniform(0.38, 0.60)))
            sr = (float(rng.uniform(0.55, 0.75)), float(rng.uniform(0.38, 0.60)))
            feats = hud.calculate_geometric_features(_make_pose_landmarks(nose, sl, sr))

            orig_scaled = scaler.transform([list(feats)])
            fast_scaled = fast_scaler.transform_into_row(feats)
            np.testing.assert_allclose(fast_scaled, orig_scaled, rtol=0, atol=1e-12)

            p_orig = rf_model.predict_proba(orig_scaled)[0]
            p_fast = rf_model.predict_proba(fast_scaled)[0]
            np.testing.assert_allclose(p_fast, p_orig, rtol=0, atol=1e-12)
            self.assertEqual(int(np.argmax(p_fast)), int(np.argmax(p_orig)))


if __name__ == "__main__":
    unittest.main()
