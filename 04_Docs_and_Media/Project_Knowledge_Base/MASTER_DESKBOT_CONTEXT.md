# DeskBot OS — Master Project Context (Single-File AI Brain Dump)

**Repository:** `D:\Marwadi University (D)\DeskBot`  
**Academic Context:** Om Kasvala | B.Tech. ICT (Semester 8, `01CT3801`, 2026–27), Marwadi University  
**Last Audited:** 2026-12-31 (read-only audit against actual files on disk)

---

## 1. Executive Summary & Current Versions

**DeskBot OS** is a three-node smart posture, wellness, and live WhatsApp notification companion designed around a physical desk robot running on a **2000 mAh 1S LiPo** pack.

| Subsystem | Active Entry Point | Current Version | Status |
| --- | --- | --- | --- |
| **Desktop AI Engine & HUD** | `01_AI_Engine/deskbot_hud.py` | **`3.9.0`** (`HUD_BUILD=390`) | Stabilized (30/30 Python/cross-node tests passing) |
| **ESP8266 Firmware** | `02_Hardware_Firmware/DeskBot_Final/DeskBot_Final.ino` | **`4.6`** (`FW_VERSION`) | **FROZEN through Review 2** (signed HTTPS OTA + SW battery stub) |
| **Android Companion App** | `03_Android_App/` (`com.deskbot.os`) | **`1.0.1`** (`versionCode=10001`) | Room v10, Pass A/B perf polish verified on Nothing Phone (1) |
| **Custom KiCad PCB** | `02_Hardware_Firmware/DeskBot_Final/PCB_KiCad/DeskBot_PCB/` | Schematic complete (`29` parts) | `DeskBot_PCB.kicad_pcb` is `79 B` (0 footprints — layout not yet routed) |

---

## 2. End-to-End Architecture & Data Flow

```text
+-----------------------------------+        LAN UDP :4210 (2.0s / 3.5s ECO, <=255B)
|  PC Vision Engine (Windows)       |----------------------------------------------------+
|  01_AI_Engine/deskbot_hud.py      |                                                    |
|  MediaPipe Pose/Face/EfficientDet |                                                    v
|  RandomForest v3 (14 features)    |        AWS IoT Core (MQTT/TLS :8883)    +---------------------+
|  SQLite WAL (deskbot_local.db)    |<--------------------------------------->| ESP-12F / ESP8266   |
+-----------------------------------+    deskbot/posture/live (QoS 0)         | Firmware v4.6       |
              ^                          deskbot/analytics/sync (QoS 1)       | SH1106 128x64 OLED  |
              |                          deskbot/ai/delays/{set,ack,state}    | TTP223 Touch (D5)   |
              |                          deskbot/hud/{state,cmd}              | Piezo Buzzer (D6)   |
              |                                                               | 2000 mAh LiPo       |
              |                          +----------------------------------->+---------------------+
              +------------------------->| Android Companion App (Kotlin)     |
               AWS IoT Core (TLS :8883)  | 03_Android_App (com.deskbot.os)    |
                                         | Compose + Room v10 + DataStore     |
                                         | NotificationListener (WA/WA Biz)   |
                                         | deskbot/notifications/stream (QoS0)|
                                         | deskbot/tasks/sync (max 6, QoS 1)  |
                                         | deskbot/timetable/sync (max 10)    |
                                         | deskbot/device/{state,water_ack}   |
                                         | deskbot/ota/{trigger,status}       |
                                         +------------------------------------+
```

---

## 3. Verified Key Metrics & Benchmarks

- **Desktop AI Engine (`01_AI_Engine`):**
  - `posture_data_real.csv`: **`39,109` lines** (`5,199,713` bytes); `posture_data.csv`: **`301` lines** (`61,351` bytes).
  - `posture_model_v3.pkl`: **`23,279.1 KB`**, `100` trees, `14` features (`4` geometric + `10` landmarks), cold load `2,183.4 ms`, infer median **`19.791 ms`** / p95 **`46.661 ms`**.
  - `posture_model_v2.pkl`: **`159.5 KB`**, `100` trees, `10` features (landmarks only), cold load `2,175.5 ms`, infer median **`4.438 ms`** / p95 **`5.215 ms`**.
  - Scalar math optimizations: `calculate_geometric_features` **`13.2×`** (`7.67 → 0.58 µs`), `calculate_ear` **`17.2×`** (`17.89 → 1.04 µs`), `FastPostureScaler` **`9.3×`** (`28.49 → 3.07 µs`).
  - SQLite WAL + `AsyncDbWriter`: 500 inserts dropped from **`3,800.6 ms`** → **`0.36 ms`** main-thread block (`1.88 ms` total flush).
  - 30s soak test (`tools/soak_test.py`): `2,196` ticks, `73.2` avg FPS, `0` failed/dropped DB rows, **`0.031 s`** teardown.
  - Automated tests: **`30 / 30`** Python + cross-node `unittest` passing.
- **Android Companion App (`03_Android_App`, Nothing Phone (1) `A063`, Android 15, `120 Hz` / `8.33 ms` budget):**
  - Pass A (`OledPreviewCard` cached `4×` `ImageBitmap`) + Pass B (static `DotLed`, `contentType=`, `remember { SimpleDateFormat }`):
    - **`DESK`:** median **`18 ms → 8 ms`** (`2.25×` faster), janky **`14.42% → 3.17%`**, slow draw **`31 → 0`**.
    - **`HOME`:** median **`17 ms → 9 ms`**, legacy janky **`100.00% → 29.74%`**, slow draw **`33 → 2`**.
    - **`REPORT`:** **`8 ms`** median, `2.80%` janky, `0` slow draw.
    - **`SETTINGS`:** **`8 ms`** median, `3.75%` janky, `0` missed vsync.
  - Automated tests: `FirmwareContractSyncTest` **`BUILD SUCCESSFUL`** (Gradle 8.7 offline).

---

## 4. Locked Hardware Summary

- **MCU:** `U3` `ESP-12F` (`RF_Module:ESP-12E`)
- **Power / Charging:** `J1` USB-C `GCT_USB4125`, `F1` `1.1A` polyfuse, `D1` `SMAJ5.0A` TVS, `U1` `TP4056-42-ESOP8`, `J2` `JST-PH` 2-pin battery (`2000 mAh` 1S LiPo), `U2` `AMS1117-3.3` (`SOT-223-3`).
- **Firmware GPIOs (`DeskBot_Final.ino`):**
  - `GPIO12` (`D6`): `BUZZER_PIN` (`BUZZER_IDLE_LEVEL HIGH`)
  - `GPIO14` (`D5`): `TOUCH_PIN` (`TTP223` capacitive touch sensor for water ACK)
  - `A0`: `BATTERY_ADC_PIN` (`BATTERY_ADC_CALIBRATED = false` → displays `--`)
  - `I2C`: SH1106 `128×64` OLED (`0x3C`, `OLED_RESET = -1`)
- **PCB Schematic (`DeskBot_PCB.kicad_sch`):** `29` components total (see `02_Hardware_Firmware_Details.md` for full BOM & discrepancy note on `BZ1` / `GPIO14` vs firmware `GPIO12`).

---

## 5. Known Bugs, Discrepancies & Next Steps

1. **GPIO discrepancy (KiCad vs Firmware):** Firmware uses `BUZZER_PIN = 12 (D6)` and `TOUCH_PIN = 14 (D5)`; user prompt notes `BZ1` NPN driver on `GPIO14` — verify netlist before routing `DeskBot_PCB.kicad_pcb` (`79 B`, currently empty!).
2. **Firmware OTA MQTT disconnect (post-Viva):** `handleOtaTrigger` in `DeskBot_Final.ino` does not call `client.disconnect()` before opening the second BearSSL HTTPS socket.
3. **Onboarding Step 1 copy:** Hardcoded fallback string shows `FW 4.5` when `deviceHeartbeat?.fwVersion` is null (`OnboardingAndSettings.kt:110`).
4. **Android UI follow-ups (optional redesign):** `MainActivity.kt` has 23 root `collectAsState()` calls; `HomeScreen`/`BridgeScreen`/`ReportScreen` use eager `Column(verticalScroll)` (`BRIDGE` shows UI-thread spikes when 66 discovered chats are present).
5. **Next Immediate Steps:**
   - Complete KiCad PCB layout routing in `DeskBot_PCB.kicad_pcb` (after confirming `GPIO12`/`GPIO14` assignment).
   - Run 60-minute desktop soak (`python 01_AI_Engine/tools/soak_test.py --minutes 60 --out-dir soak_out`) and 5-drill hardware chaos test before Review 2.
   - Calibrate `A0` voltage divider before flipping `BATTERY_ADC_CALIBRATED = true`.

---

## 6. Knowledge Base Index

- [`01_AI_Engine_Details.md`](01_AI_Engine_Details.md) — Desktop AI Engine, ML models, SQLite, MQTT, tests & tools
- [`02_Hardware_Firmware_Details.md`](02_Hardware_Firmware_Details.md) — ESP8266 v4.6 firmware, contracts & KiCad `29`-part BOM
- [`03_Android_App_Details.md`](03_Android_App_Details.md) — Android v1.0.1 inventory, permissions, perf audit & redesign snapshot
- [`04_Docs_Media_and_Timeline.md`](04_Docs_Media_and_Timeline.md) — Docs/media inventory, Git timeline & complete repo tree map
