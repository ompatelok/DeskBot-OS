# 01 — Desktop AI Engine & HUD Details (`01_AI_Engine/`)

**Active Entry Point:** `01_AI_Engine/deskbot_hud.py` (`HUD_VERSION = "3.9.0"`, `HUD_BUILD = 390`)  
**Python Environment:** Python `3.12.10` (`cv2 4.13.0`, `mediapipe 0.10.35`, `numpy 2.2.6`, `pandas 2.2.2`, `sklearn 1.5.2`, `joblib 1.5.3`, `requests 2.34.2`, `AWSIoTPythonSDK 1.6.0`).

---

## 1. File-by-File Inventory

| Path | Purpose |
| --- | --- |
| `01_AI_Engine/deskbot_hud.py` | Active desktop app: `860×540` OpenCV HUD (`640×540` camera + `220px` sidebar), hidden Tkinter dialogs, MediaPipe Pose/Face/Object inference, RF v3 classifier, WAL async SQLite logger, LAN UDP `4210`, AWS IoT Core MQTT/TLS. |
| `01_AI_Engine/posture_interference_live_V3.spec` | PyInstaller spec (updated to point to `deskbot_hud.py`). |
| `01_AI_Engine/deskbot_config.json` | Runtime config (device ID, `ai_delays`, network UDP/heartbeat, AWS endpoint `[REDACTED]` & port `8883`). |
| `01_AI_Engine/deskbot_local.db` | Production local SQLite DB (`session_logs`, `1,374` rows audited). |
| `01_AI_Engine/efficientdet_lite0.tflite` | Phone detection TFLite model (`4.6 MB`). |
| `01_AI_Engine/face_landmarker.task` | MediaPipe Face Landmarker model (`3.76 MB`). |
| `01_AI_Engine/models/pose_landmarker_lite.task` | MediaPipe Pose Landmarker Lite (`5.78 MB`). |
| `01_AI_Engine/models/posture_model_v3.pkl` | Active Random Forest bundle (`23.8 MB`, `100` trees, `14` features). |
| `01_AI_Engine/models/posture_model_v2.pkl` | Legacy Random Forest bundle (`163 KB`, `100` trees, `10` features). |
| `01_AI_Engine/training_pipeline/data_collector.py` | Training data collection script. |
| `01_AI_Engine/training_pipeline/train_model.py` | Random Forest training script. |
| `01_AI_Engine/training_pipeline/posture_data_real.csv` | Real labeled dataset (**`39,109` lines**, `5,199,713` bytes). |
| `01_AI_Engine/training_pipeline/posture_data.csv` | Small sample dataset (**`301` lines**, `61,351` bytes). |
| `01_AI_Engine/legacy_versions/` | Archived `posture_aws_bridge.py`, legacy HUD V2/V3 scripts, and archived stray `.crt` (`[REDACTED]`). |
| `01_AI_Engine/certs/` | AWS IoT Core Root CA, device cert, and private key (**`[REDACTED]` — never commit/log**). |
| `01_AI_Engine/tools/soak_test.py` | Configurable desktop soak harness (`--seconds` / `--minutes 60`), Win32 RSS/Private Bytes, CSV/JSON output. |
| `01_AI_Engine/tools/benchmark_v2_vs_v3.py` | Read-only subprocess benchmark comparing `v2` vs `v3` separately. |
| `01_AI_Engine/tests/test_geometry_and_ml.py` | 6 tests: side-effect-free import, scalar geo/EAR parity, `> 0.42` safeguard, `v3` RF parity. |
| `01_AI_Engine/tests/test_state_and_config.py` | 6 tests: state priority, Focus %, atomic config/corrupt recovery, `ai_delays`, backoff, `DemandGate` hysteresis. |
| `01_AI_Engine/tests/test_mqtt_and_hw_contract.py` | 7 tests: FW contract check, `<=255 B` payload, offline coalescing, PUBACK paths, bounded queues, LAN/AWS health. |
| `01_AI_Engine/tests/test_db_and_stress.py` | 8 tests: WAL/NORMAL/indexes, `AsyncDbWriter` drain & error surfacing, frozen-frame & resume recovery, single-instance mutex, 400-frame render soak. |
| `01_AI_Engine/tests/test_cross_node_contract.py` | 3 tests: cross-checks Desktop + Android + Firmware topics, UDP `4210`, `255 B` limit, privacy/battery invariants. |

---

## 2. AI Pipeline, Classifier & Demand-Gating

- **Modes & stride:** `BALANCED` (infer every `3rd` frame), `ECO_BG` (infer every `5th` frame, display capped at `20 fps`).
- **Demand-Gating (`DemandGate`):**
  - `PoseLandmarker` runs every active inference stride.
  - `FaceLandmarker` & `EfficientDet` are skipped when `PAUSED`, `Camera Reconnecting`, or sustained `Not At Desk` (`>= 6` history frames AND `>= 2.0s` continuous absence). Exit requires `2` consecutive pose frames (`>= 0.15s`).
  - When gated: `face_status = "UNKNOWN"`, `phone_status = "UNKNOWN"`, `drowsy_accumulated = 0.0`, `phone_accumulated = 0.0`.
- **Feature extraction (14 features, zero-allocation scalar math):**
  - `shoulder_width`, `neck_length`, `slouch_ratio`, `shoulder_tilt_angle`
  - Landmarks `0` (nose), `1` (L eye inner), `2` (L eye), `11` (L shoulder), `12` (R shoulder) `(x, y)`
- **Deterministic safeguards & defaults:**
  - Spine-ratio safeguard: overrides `Slouching` → `Good Posture` when `slouch_ratio > 0.42`.
  - Drowsiness: EAR `< 0.22` (`drowsy_delay = 3s`).
  - Phone: `EfficientDet-Lite0` `score_threshold = 0.30` (`phone_delay = 10s`).
  - Slouch delay: `slouch_delay = 5s`.
  - Focus score: `max(0, min(100, 100 - int(slouch*2 + phone*3 + drowsy*5)))`.
- **Model Accuracy:** `TBD` (exact train/test confusion matrix not stored as text in `01_AI_Engine/`).

---

## 3. MQTT Topics, Heartbeats & Payloads

| Topic | Direction | QoS / Retain | Payload |
| --- | --- | --- | --- |
| LAN UDP `4210` | PC → ESP8266 | Broadcast (`2.0s`/`3.5s`) | `{"posture": str, "focusScore": int}` (`<= 255 B`) |
| `deskbot/posture/live` | PC → Cloud | QoS 0, no retain | `{"posture": str, "focusScore": int}` (heartbeat `30.0s`, score delta `>= 5`) |
| `deskbot/analytics/sync` | PC → Cloud | QoS 1, no retain | `{"device": str, "batch_ts": int, "records": [{"id","user","time","state"}]}` (`<= 120 KB`, PUBACK-gated) |
| `deskbot/ai/delays/set` | Android → PC | QoS 1, no retain | Validates `device` & integers `1..300` for `slouch_delay`, `drowsy_delay`, `phone_delay` |
| `deskbot/ai/delays/ack` | PC → Android | QoS 1, no retain | `{"device","requestId","status":"applied","schemaVersion":1,"ai_delays":{...}}` |
| `deskbot/ai/delays/state` | PC → Android | QoS 1, **retained** | Current confirmed `ai_delays` snapshot |
| `deskbot/hud/state` | PC → Android | QoS 1, **retained** | `{"device","version","build","upd_status","ts"}` |
| `deskbot/hud/cmd` | Android → PC | QoS 1, no retain | `{"cmd":"update","url":"https://...","version","sha256"}` |

---

## 4. SQLite Schema & Resilience

- **Database:** `deskbot_local.db` (`PRAGMA journal_mode=WAL`, `PRAGMA synchronous=NORMAL`, `busy_timeout=5000`).
- **Table `session_logs`:** `id INTEGER PRIMARY KEY AUTOINCREMENT, user TEXT, timestamp DATETIME DEFAULT CURRENT_TIMESTAMP, ai_state TEXT, synced_to_cloud BOOLEAN DEFAULT 0`.
- **Indexes:** `idx_session_logs_synced_id (synced_to_cloud, id)`, `idx_session_logs_timestamp (timestamp)`.
- **Bounded queues:** `live_tx_queue (8)`, `batch_tx_queue (256)`, `acked_row_ids_queue (512)`, `ai_delay_update_queue (32)`.
- **Single-instance guard:** Win32 mutex `Local\DeskBot_HUD_SingleInstance` (bypass: `DESKBOT_ALLOW_MULTI_INSTANCE=1`).
- **Camera recovery:** `CAP_DSHOW → CAP_MSMF → default`, frozen-frame detection (`>= 20` identical frames & `>= 4.0s`), sleep/resume reopen (`raw_gap > 5.0s`).
- **Logs:** Rotating `logs/deskbot.log` (`1 MB × 3`, no credentials).

---

## 5. Run & Verification Commands

```powershell
# Run desktop HUD
python 01_AI_Engine\deskbot_hud.py

# Run all 30 unit + cross-node tests
Set-Location "D:\Marwadi University (D)\DeskBot\01_AI_Engine"
python -m unittest discover -s tests -v

# Run 60-minute soak test
python 01_AI_Engine\tools\soak_test.py --minutes 60 --interval 30 --out-dir soak_out

# Compare v2 vs v3 in separate subprocesses (read-only)
python 01_AI_Engine\tools\benchmark_v2_vs_v3.py
```
