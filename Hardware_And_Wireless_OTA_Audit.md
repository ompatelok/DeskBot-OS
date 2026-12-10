# DeskBot OS — Hardware Pinout & Wireless OTA Baseline Audit

**Date:** December 9, 2026  
**Scope:** Strictly read-only audit across `02_Hardware_Firmware` (`DeskBot_Final.ino` v4.5), `01_AI_Engine` (`deskbot_hud.py` v3.8), and `03_Android_App` (`com.deskbot.os`). Zero firmware, Python, or Kotlin code was modified.

---

## 1. Exact ESP8266 Pinout & Peripheral Map (`DeskBot_Final.ino`)

### 1.1 Board, Flash & Core Libraries
- **Target Board:** NodeMCU 1.0 (ESP-12E Module / ESP8266)
- **Expected Flash Layout:** `4MB (FS:1MB OTA:~1019KB)` (required for dual-bank OTA + LittleFS partition preservation)
- **Filesystem:** `<LittleFS.h>` (`LittleFS.begin()`, `CFG_PATH`, `USE_PERSISTENCE = 1`; `SPIFFS` is **not** used)
- **OTA Library Included:** `<ArduinoOTA.h>` + `<ESP8266mDNS.h>` + `<WiFiUdp.h>`
- **HTTP Pull OTA (`ESP8266httpUpdate`):** **Not included** (`ESP8266httpUpdate.h` is absent; firmware only supports push-based `ArduinoOTA` on LAN port `8266`).

### 1.2 GPIO & Peripheral Assignments
| Peripheral | Firmware Constant / Init | Physical Pin / GPIO | Configuration & Notes |
| :--- | :--- | :--- | :--- |
| **SH1106 128×64 OLED** | `Adafruit_SH1106G display(128, 64, &Wire, -1)` (`OLED_RESET = -1`) | Default ESP8266 I2C: `D2` (`GPIO4` SDA), `D1` (`GPIO5` SCL) | `Wire.begin()`, `Wire.setClock(400000L)`, I2C address `0x3C`. Contrast levels: `150` normal, `255` high, `240` alert, `40` dim (`AUTO_DIM = 1`), `50` low-bat. |
| **Passive Buzzer** | `#define BUZZER_PIN 12` (`BUZZER_IDLE_LEVEL HIGH`) | `D6` (`GPIO12`) | `pinMode(BUZZER_PIN, OUTPUT)`, `digitalWrite(BUZZER_PIN, HIGH)`. Non-blocking tick sequencer; `audioStop()` silences PWM before OTA flash writes. |
| **Capacitive Touch Sensor** | `#define TOUCH_PIN 14` | `D5` (`GPIO14`) | `pinMode(TOUCH_PIN, INPUT)`. Debounced tap/double-tap/long-press input (`pollTouch`). |
| **Battery Voltage Sense** | `#define BATTERY_ADC_PIN A0` | `A0` (`ADC0`) | `pinMode(BATTERY_ADC_PIN, INPUT)`. Averages 16 `analogRead(A0)` samples, **gated OFF** by `BATTERY_ADC_CALIBRATED = false` and `BATTERY_ADC_ENABLED = false` (`ADC_EMPTY_RAW = 520`, `ADC_FULL_RAW = 740`, `V_EMPTY = 3.20f`, `V_FULL = 4.20f`). |
| **Status LEDs / Wake Pins** | None defined | — | No discrete status LED pin or `D0`/`GPIO16` deep-sleep wake pin is configured. |

---

## 2. Current OTA & Remote Command Flow

### 2.1 Firmware Side (`DeskBot_Final.ino`)
- **Boot Auto-Open:** When Wi-Fi connects (`onWifiUp`), if `!otaBegun`, firmware automatically calls `openOtaWindow(now)`, opening `ArduinoOTA` (`hostname = "deskbot"`, `OTA_PASSWORD = ""` unless overridden in `secrets.h`) for `OTA_WINDOW_MS = 600000UL` (10 minutes).
- **Remote MQTT Trigger (`deskbot/device/cmd`):**
  - Sending `{"cmd": "ota"}` invokes `openOtaWindow(now)`, setting `otaState = OTA_STATE_WINDOW_OPEN`, `otaUntil = now + 600000UL`, and immediately calling `publishState()`.
  - Sending `{"cmd": "reboot"}` sets `rebootPending = true` (`rebootAt = now + 400UL`).
- **Heartbeat Telemetry (`deskbot/device/state`):**
  - `publishState()` publishes JSON (`"v":1, "online":true, "fw":"4.5", "bat":-1, "batCalibrated":false, "dnd":..., "buzzer":..., "rssi":..., "feed":..., "heap":..., "reset":"...", "ota":"active"|"idle", "ip":"..."`).
- **Flashing & Rollback Safety (`openOtaWindow`):**
  - `onStart`: Differentiates `U_FLASH` (preserves LittleFS) vs. `U_FS` (calls `LittleFS.end()`), calls `audioStop()` to prevent PWM/SPI flash jitter, and draws progress bar on SH1106 OLED.
  - `onProgress`: Calls `ESP.wdtFeed()` and renders percentage + bar.
  - `onEnd`: Displays `"MD5 VERIFIED OK"` / `"Tasks/Schedule Kept"` and reboots.
  - `onError`: Displays exact error (`AUTH FAILED`, `BEGIN FAILED`, `CONNECT FAILED`, `RX TIMEOUT`, `MD5/END FAILED`), guarantees rollback to existing `v4.5` with LittleFS intact, and clears error screen after 4s.
- **PC Helper Script (`02_Hardware_Firmware/DeskBot_Final/ota_push.ps1`):** Discovers `deskbot.local` (or scans `/24` LAN subnets for TCP port `8266`) and invokes `espota.py` with a pre-compiled `.bin`.

### 2.2 Android App Side (`SettingsBottomSheet` & `MqttManager.kt`)
- `MqttManager.deviceHeartbeat` parses `fw`, `bat`, `batCalibrated`, `rssi`, `dnd`, `buzzer`, `ota`, and `ip` from `deskbot/device/state`.
- `SettingsBottomSheet` (`DEVICE & OTA` group) displays `v4.5`, `-- · NOT CALIBRATED` (when `!batCalibrated`), LAN IP, optional `OledPreviewScreen.OTA` preview, and `"TRIGGER OTA UPDATE WINDOW (10M)"` (with confirmation dialog) calling `mqttManager.triggerOtaWindow()` → `{"cmd":"ota"}` on `deskbot/device/cmd` (QoS 1).

---

## 3. PC HUD (`DeskBot_HUD.exe`) & Android Update State

| Subsystem | Current Version Reporting | Current Update Mechanism | Missing for Wireless / Self-Update |
| :--- | :--- | :--- | :--- |
| **ESP8266 Firmware** | `FW_VERSION = "4.5"` on `deskbot/device/state` (`"fw":"4.5"`). | LAN-only `ArduinoOTA` push (`espota.py` / Arduino IDE on port `8266`) during 10m window. | No `ESP8266httpUpdate` / HTTPS `.bin` pull from GitHub Releases/S3; cannot update firmware remotely from Android without a PC on the same LAN. |
| **PC HUD (`deskbot_hud.py` / `DeskBot_HUD.exe`)** | `WINDOW_TITLE = "DeskBot HUD v3.8"`, `DEFAULT_CONFIG["version"] = "3.8.0-ModeSelectableHUD"`. | Remote AI delay reload via `deskbot/ai/delays/set` (atomic `deskbot_config.json` write). No executable/code updater. | No version heartbeat to MQTT/Android, no manifest check against GitHub/S3, and no self-update launcher for `DeskBot_HUD.exe` / Python bundle. |
| **Android App (`03_Android_App`)** | `versionCode = 10001`, `versionName = "1.0.1"` in `app/build.gradle.kts`. | Manual `adb install` or Play Store distribution. | No in-app update check (`AppUpdateManager` / version manifest check) or firmware-version mismatch banner comparing Android expected FW vs. `deviceHeartbeat.fwVersion`. |

---

## 4. 2000 mAh LiPo & Power Path Notes

- **Battery Sensing State:** `BATTERY_ADC_CALIBRATED = false` and `BATTERY_ADC_ENABLED = false` in `DeskBot_Final.ino`. `updateBattery()` reads `A0` (`16` samples) only when enabled/calibrated; otherwise `batteryPct` remains `-1` (`batCalibrated: false` → `--` on OLED and `-- · NOT CALIBRATED` in Android).
- **Sleep & Power-Saving Behavior:**
  - `WiFi.setSleepMode(WIFI_MODEM_SLEEP)` with `WIFI_TX_DBM = 14.0f` (reduced from max 20.5 dBm).
  - `AUTO_DIM = 1` dims OLED contrast from `150` to `40` after inactivity; `AUTO_SCREEN_OFF = 0` keeps screen on.
  - **No ESP8266 Deep Sleep / Light Sleep:** `ESP.deepSleep()` is not used because `GPIO16` (`D0`) is not wired to `RST`, and continuous `ArduinoOTA.handle()`, `pollLanUdp()`, and `client.loop()` require active Wi-Fi.
- **Wireless OTA & Custom PCB Constraints:**
  1. **Minimum Battery Threshold Before Flashing:** Flash erase/write + sustained Wi-Fi RX during OTA draws peak current (`~85–110+ mA` with brownout risk below `~3.4V`). Until `A0` calibration is enabled, OTA should only be run on USB power; once `BATTERY_ADC_CALIBRATED = true`, firmware should enforce a minimum SoC/voltage gate (e.g., `>= 3.65V` / `>= 25%` rested or USB-present) before accepting `OTA_STATE_UPDATING`.
  2. **2000 mAh LiPo & PCB Layout:** Custom PCB should include `TP4056` USB-C charging + load-sharing / `AMS1117-3.3` (or low-dropout `ME6211`/`AP2112` for lower quiescent current on 2000 mAh pack), a `100 kΩ / 220 kΩ` precision divider on `A0` (scaling `4.20V` safely within ESP8266 `A0` `0–1.0V` / NodeMCU `0–3.3V` divider range — verify bare ESP-12F vs. NodeMCU built-in `220k/100k` divider before PCB fab!), and hardware `D1`/`D2` I2C pull-ups.
