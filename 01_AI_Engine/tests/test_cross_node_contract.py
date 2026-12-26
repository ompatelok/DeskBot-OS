"""Stage 3 cross-node contract verification across Desktop, Android, and read-only Firmware.

Verifies shared MQTT topics, LAN UDP port 4210, <= 255 B UTF-8 JSON limits, and key parity
without modifying any firmware, Android, or production config/DB file.
"""

import json
import pathlib
import re
import sys
import unittest

AI_DIR = pathlib.Path(__file__).resolve().parent.parent
REPO_ROOT = AI_DIR.parent
if str(AI_DIR) not in sys.path:
    sys.path.insert(0, str(AI_DIR))

import deskbot_hud as hud


class TestCrossNodeContract(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ino = (REPO_ROOT / "02_Hardware_Firmware" / "DeskBot_Final" / "DeskBot_Final.ino").read_text(
            encoding="utf-8", errors="replace"
        )
        cls.android_mqtt = (
            REPO_ROOT / "03_Android_App" / "app" / "src" / "main" / "java" / "com" / "deskbot" / "os" / "MqttManager.kt"
        ).read_text(encoding="utf-8", errors="replace")
        cls.android_manifest = (
            REPO_ROOT / "03_Android_App" / "app" / "src" / "main" / "AndroidManifest.xml"
        ).read_text(encoding="utf-8", errors="replace")

    def test_shared_topics_match_across_desktop_android_and_firmware(self):
        # Firmware <-> Android core topics
        fw_topics = dict(re.findall(r'#define\s+(T_\w+)\s+"([^"]+)"', self.ino))
        expected_fw_topics = {
            "deskbot/posture/live",
            "deskbot/notifications/stream",
            "deskbot/settings/dnd",
            "deskbot/settings/intervals",
            "deskbot/tasks/sync",
            "deskbot/timetable/sync",
            "deskbot/device/cmd",
            "deskbot/device/water_ack",
            "deskbot/device/events",
            "deskbot/device/state",
            "deskbot/ota/trigger",
            "deskbot/ota/status",
        }
        self.assertTrue(expected_fw_topics.issubset(set(fw_topics.values())))
        for topic in expected_fw_topics:
            self.assertIn(f'"{topic}"', self.android_mqtt, f"Missing topic in Android MqttManager.kt: {topic}")

        # Desktop <-> Android shared topics
        desktop_android_topics = [
            hud.AWS_LIVE_TOPIC,
            hud.AWS_SYNC_TOPIC,
            hud.AWS_AI_DELAYS_SET_TOPIC,
            hud.AWS_AI_DELAYS_ACK_TOPIC,
            hud.AWS_AI_DELAYS_STATE_TOPIC,
            hud.AWS_HUD_STATE_TOPIC,
            hud.AWS_HUD_CMD_TOPIC,
        ]
        for topic in desktop_android_topics:
            self.assertIn(f'"{topic}"', self.android_mqtt, f"Missing desktop topic in Android MqttManager.kt: {topic}")

    def test_udp_port_and_255_byte_limits_match(self):
        self.assertIn("LAN_UDP_PORT  = 4210", self.ino)
        self.assertEqual(hud.UDP_PORT, 4210)
        self.assertIn("char buf[256];", self.ino)
        self.assertLessEqual(hud.MAX_LIVE_PAYLOAD_BYTES, 255)
        self.assertIn("MAX_NOTIF_JSON_BYTES = 255", self.android_mqtt)

        # Verify desktop live payload worst-case fits comfortably inside 255 bytes
        for state_name in ("Good Posture", "Slouching", "Phone Distraction", "Drowsy / Sleeping", "Not At Desk"):
            raw = hud.encode_live_payload({"posture": state_name, "focusScore": 100})
            self.assertLessEqual(len(raw), 255)
            decoded = json.loads(raw.decode("utf-8"))
            self.assertEqual(decoded["posture"], state_name)

    def test_privacy_and_battery_invariants_preserved(self):
        self.assertNotIn("READ_CONTACTS", self.android_manifest)
        self.assertIn("BATTERY_ADC_CALIBRATED", self.ino)
        self.assertIn("batCalibrated", self.ino)
        self.assertIn("publishNotification(payload: String)", self.android_mqtt)
        self.assertIn("@Deprecated", self.android_mqtt)


if __name__ == "__main__":
    unittest.main()
