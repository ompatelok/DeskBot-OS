# DeskBot OS â€” Comprehensive Master Project Specification

```
====================================================================================================
PROJECT:        DeskBot OS â€” Smart Posture, Wellness & Tactile Notification Companion
CANDIDATE:      Om Kasvala | B.Tech. ICT (Semester 8, Academic Year 2026â€“27)
INSTITUTION:    Marwadi University, Department of Information & Communication Technology
COURSE CODE:    01CT3801 â€” Major Project
DOCUMENT VER:   v4.7-Master (DeskBot OS v2.0 Release)
DATE:           December 9, 2026
====================================================================================================
```

---

## 1. Project Identity & Academic Metadata

### 1.1 Project Overview
**DeskBot OS** is an intelligent, cyber-physical desktop health companion and notification bridge engineered to prevent musculoskeletal disorders (MSD), digital eye strain, and dehydration among desk-bound knowledge workers and students. 

The system unifies:
1. **An On-Desk Cyber-Physical Terminal** built on an ESP8266 microcontroller featuring a 1.3-inch SH1106 128Ã—64 monochrome OLED display, a non-blocking PWM audio sequencer, capacitive touch feedback, and local flash memory (`LittleFS`).
2. **A Computer Vision AI Engine** executing locally on the workstation (Python, OpenCV, MediaPipe), processing live video frames to classify spinal ergonomics, slouching, neck deviation, and distraction states using a hybrid Machine Learning model backed by an analytical Spine Ratio safeguard.
3. **An Android Companion Application (`03_Android_App`)** developed in Kotlin with Jetpack Compose, featuring a bespoke **Tactile Dot Matrix** user interface, a Play Store-compliant WhatsApp Notification Bridge, Room Database v9 telemetry persistence, and dual-way synchronization for daily tasks and academic timetables.
4. **A Cost-Optimized Dual-Path Telemetry Fabric** combining low-overhead AWS IoT Core (MQTT over TLS 8883 / WebSockets SigV4) with zero-latency LAN UDP broadcast (Port 4210) for local offline operation.

```
                           +-------------------------------------+
                           |    Workstation AI Engine (Python)   |
                           |  - MediaPipe Pose & Face Landmarks  |
                           |  - 38k Sample RF/MLP + Spine Ratio  |
                           |  - OpenCV HUD & Session Aggregator  |
                           +------------------+------------------+
                                              |
                        LAN UDP :4210         |  MQTT TLS :8883
                        (Local Low-Latency)   |  (AWS IoT Core)
                                              v
+-------------------------------+      +---------------------------------+
|   ESP8266 DeskBot Terminal    |<====>|    Android Companion App (OS)   |
| - SH1106 128x64 OLED Display  | MQTT | - Tactile Dot Matrix Interface  |
| - D6 PWM Melody Sequencer     | TLS  | - Room v9 Telemetry Database    |
| - D5 Debounced Touch Sensor   | :8883| - Zero-Backlog WhatsApp Bridge  |
| - LittleFS State Persistence  |      | - Task & Timetable Local Sync   |
+-------------------------------+      +---------------------------------+
```

### 1.2 Academic Information & Examination Milestones
- **Student Name:** Om Kasvala
- **Degree Program:** Bachelor of Technology (B.Tech.) in Information & Communication Technology (ICT)
- **Enrollment / Academic Term:** 8th Semester (Final Year Capstone Project)
- **Subject Code & Title:** `01CT3801` â€” Project Phase II / Major Project
- **Academic Year:** 2026â€“2027
- **University:** Marwadi University, Rajkot, Gujarat, India

#### Official Project Examination Milestones
| Milestone Stage | Target Date Range | Critical Deliverables / Status |
| :--- | :--- | :--- |
| **Project Review 1** | November 25â€“28, 2026 | Architecture verification, working firmware v4.5, Tactile Dot Matrix Android app, Play Store compliance audit, live MQTT sync demonstration. |
| **Project Review 2** | January 20â€“23, 2027 | Field testing ergonomics dataset, power profile & A0 ADC battery telemetry calibration, custom PCB schematic review, hardware enclosure finalization. |
| **Guide Final Approval** | January 29, 2027 | Complete project documentation sign-off, source code audit, test coverage verification (15/15 unit tests passing). |
| **Final Report Draft Submission** | February 1, 2027 | Bound IEEE-compliant final capstone thesis submission to departmental library and internal evaluators. |
| **Final Defense & Viva Voce** | February 10â€“13, 2027 | External viva examination, live physical system demonstration, technical defense before panel. |

---

## 2. Multi-Semester Evolution (Sem 6 â†’ Sem 7 â†’ Sem 8)

The DeskBot system represents an evolutionary three-semester engineering lifecycle advancing from an early laboratory proof-of-concept into a hardened, cost-effective, production-ready IoT appliance.

```
+---------------------------------------------------------------------------------------------------+
| SEMESTER 6: Foundation & Prototyping (Jan 2025 - May 2025)                                       |
| - ESP8266 + SH1106 OLED breadboard circuit & basic I2C communication.                             |
| - 3D-printed desk enclosure v1 (Fusion 360, 60-degree fixed viewing angle).                       |
| - Python MediaPipe Pose AI engine: 38,000 ergonomic training samples + Spine Ratio safeguard.    |
| - Real-time OpenCV HUD rendering live bounding boxes and posture classification.                  |
+---------------------------------------------------------------------------------------------------+
                                                  |
                                                  v
+---------------------------------------------------------------------------------------------------+
| SEMESTER 7: Expansion & Local Telemetry (Jul 2025 - Dec 2025)                                     |
| - Daily & session summary report engine: SQLite local logging, penalty metrics, compliance stats.  |
| - Multi-mode smart desk reminders: 20-20-20 eye care cadence and intelligent hydration prompts.  |
| - Initial Android companion app (Kotlin, early Jetpack Compose UI, basic MQTT connection).         |
| - Hardware capacitive touch sensor integration for physical hydration acknowledgment.            |
+---------------------------------------------------------------------------------------------------+
                                                  |
                                                  v
+---------------------------------------------------------------------------------------------------+
| SEMESTER 8: Hardening, Cost Optimization & Dot Matrix Upgrade (Jan 2026 - Feb 2027)               |
| - Cloud Cost Optimization: Separated retained sync topics from transient QoS 0 notification stream|
|   Debounced UI state changes, dual-path LAN UDP (port 4210) + AWS IoT Core TLS 8883.              |
| - ESP8266 Firmware v4.5: Non-blocking tick-based melody sequencer (D6), debounced touch (D5),      |
|   SH1106 multi-layer animations, LittleFS state persistence, Wi-Fi modem sleep, gated A0 battery. |
| - Android App Rebuild (Room DB v9 + Tactile Dot Matrix UI):                                       |
|   * Tactile Dot Matrix UI: Pure #000000 canvas, #0B0D10 cards, #00F0FF cyan accent, 4dp grid.    |
|   * Pixel-exact 128x64 OLED preview (OledPreviewCard) with 5x7 glyphs and live keystroke rendering.|
|   * Play Store-Compliant WhatsApp Bridge: Prominent disclosure, zero READ_CONTACTS, liveMode gate,|
|     progressive ONLY MY CHATS | ALL CHATS allowlist, preserved nicknames, persistent mute toggles.|
|   * ASCII Sanitizer: 1-15 char custom nicknames, emoji stripping, '?' preview warning.            |
|   * Phone-managed Tasks (max 6) & Timetable (max 10) synchronization with {"clear": true} support.|
+---------------------------------------------------------------------------------------------------+
```

### 2.1 Semester 6: Foundation & Core AI Prototyping
- **Hardware Foundation:** Assembled initial breadboard architecture pairing the ESP8266 NodeMCU v3 with a 1.3" SH1106 I2C OLED display and piezo buzzer. Verified I2C bus speeds (400 kHz) and memory limits.
- **Physical Enclosure v1:** Modeled and 3D-printed a custom desktop enclosure using PLA with a 60Â° elevated display plane to optimize line-of-sight viewing during seated desk work.
- **AI Ergonomics Engine:**
  - Built an OpenCV and MediaPipe Pose pipeline capturing 33 3D skeletal landmarks at 30 FPS.
  - Curated a benchmark dataset consisting of **38,000 labeled image samples** across five distinct postures: `GOOD_POSTURE`, `SLOUCHING`, `FORWARD_HEAD`, `AWAY`, and `PHONE_DISTRACTION`.
  - Implemented an ensemble machine learning classifier (RandomForest + Multi-Layer Perceptron) coupled with an analytical **Spine Ratio Safeguard** (ear-to-shoulder vertical displacement ratio vs. shoulder-hip angle) to prevent classification false-positives caused by loose clothing or irregular camera angles.

### 2.2 Semester 7: Expansion & System Integration
- **Session Reporting:** Engineered a local SQLite persistence architecture recording posture state changes, cumulative slouch duration, eye-break dismissals, and hydration streaks.
- **Physical Interaction Loop:** Integrated a TTP223 capacitive touch sensor beneath the top chassis surface. Tapping the desk companion immediately acknowledged active hydration alerts, updating the ergonomic compliance score.
- **Companion Mobile Prototype:** Developed an early Jetpack Compose Android client capable of reading session summaries and toggling buzzer alerts via an MQTT bridge.

### 2.3 Semester 8: Hardening, Cost Optimization & Tactile Dot Matrix Upgrade
- **Cloud/MQTT Cost Optimization:**
  - Architected strict topic separation: state persistence topics (`deskbot/tasks/sync`, `deskbot/timetable/sync`) utilize `QoS 1` with retained message options, whereas high-volume live notification streams (`deskbot/notifications/stream`) utilize strictly **`QoS 0` with `retain = false`**.
  - Implemented client-side debouncing (500 ms) across all UI edits in the Android app to prevent MQTT publish spam and cloud bill overages.
  - Added dual-path network fallback: the AI engine broadcasts posture packets over local LAN via UDP port `4210` at 10 Hz when the robot and computer share an internal subnet, bypassing AWS IoT Core entirely to achieve zero cloud operational cost during offline sessions.
- **ESP8266 Firmware v4.5 (`DeskBot_Final.ino`):**
  - **Non-blocking Melody Sequencer:** Refactored audio feedback from blocking `tone()` / `delay()` loops into a state-machine tick sequencer on GPIO12 (`D6`) with idle high output (`BUZZER_IDLE_LEVEL HIGH`), ensuring smooth 30 FPS OLED animations even while playing multi-note melodic alerts.
  - **Debounced Touch Handler:** Implemented microsecond-accurate edge detection on GPIO14 (`D5`) recognizing single taps (water ack / snooze), double taps (screen wake / menu cycle), and 1000 ms long presses (timer cancel / emergency mute).
  - **Display Engine & LittleFS Persistence:** Multi-layer OLED rendering utilizing `Adafruit_SH1106G`, including animated face emotions, penalty flash screens, sand-clock visual countdowns, and instant LittleFS flash serialization for tasks and timetables surviving power resets.
  - **Power & Battery Safeguard:** Configured Wi-Fi modem-sleep mode (`WIFI_MODEM_SLEEP`) and 90-second screen dimming. Protected the ADC analog pin (`BATTERY_ADC_ENABLED = false`) to prevent unstable readings until resistor-divider calibration is completed.
- **Android Companion App Rebuild (Room DB v9 + Tactile Dot Matrix UI):**
  - **Visual System:** Custom `DotMatrixTheme` featuring a pure `#000000` pitch canvas, `#0B0D10` surface cards, `#00F0FF` electric cyan accents, 1dp hairlines (`#23272E`), and tabular monospace typography (`FontFamily.Monospace` with `fontFeatureSettings = "tnum"`).
  - **128Ã—64 Pixel-Exact OLED Preview:** Custom Canvas component (`OledPreviewCard.kt`) faithfully rendering a 128Ã—64 dot matrix using 5Ã—7 pixel glyphs and 1px gaps, displaying custom nicknames, message word-wrapping (2 lines Ã— 20 characters), and non-ASCII character warnings.
  - **Play Store-Compliant WhatsApp Bridge:** Strict adherence to Android user privacy policies:
    * Zero `READ_CONTACTS` runtime permissions requested.
    * Prominent in-app consent disclosure before opening `BIND_NOTIFICATION_LISTENER_SERVICE` settings.
    * Anti-backlog `liveMode` gating: samples an active notification baseline on connect and silently ignores any notifications timestamped before connection time.
    * Deduplication window (4000 ms) and max-age check (90 s) ensuring zero stale notifications reach the hardware.
    * Progressive allowlist mode (`ONLY MY CHATS` vs `ALL CHATS`) with a confirmation bottom sheet, persistent muted state, and 1â€“15 character custom ASCII nicknames.
  - **Phone-Managed Tasks & Timetable:** Room v9 database storing up to 6 tasks and 10 timetable entries, syncing seamlessly with firmware LittleFS storage via `deskbot/tasks/sync` and `deskbot/timetable/sync` with full `{"clear": true}` reset support.

---

## 3. Hardware Architecture & Pinout Specification

```
+---------------------------------------------------------------------------------------------------+
| ESP8266 NodeMCU v3 Hardware Pinout                                                                |
+-------------------+---------------+-------------------+-------------------------------------------+
| Pin Name          | NodeMCU Pin   | Direction / Type  | Connected Subsystem / Notes               |
+-------------------+---------------+-------------------+-------------------------------------------+
| GPIO4             | D2            | Output / I2C SDA  | SH1106 1.3" OLED Display (Data Line)      |
| GPIO5             | D1            | Output / I2C SCL  | SH1106 1.3" OLED Display (Clock Line)     |
| GPIO12            | D6            | Output / PWM      | Passive Buzzer (Active-Low / Idle HIGH)   |
| GPIO14            | D5            | Input / Digital   | TTP223 Capacitive Touch Sensor (Active H) |
| A0                | ADC0          | Input / Analog    | 3.7V LiPo Battery Divider (0-1.0V range)  |
| 3V3 / GND         | 3V3 / GND     | Power Rails       | Regulated 3.3V Logic Bus                  |
| Vin / GND         | Vin / GND     | Power Input       | 5V USB Bus / LiPo Charging Subsystem      |
+-------------------+---------------+-------------------+-------------------------------------------+
```

### 3.1 Electrical Characteristics & Power Domains
1. **Microcontroller:** Espressif ESP8266EX operating at 80 MHz (scalable to 160 MHz for intensive crypto routines).
2. **I2C Bus:** Operating at 400 kHz Fast-Mode. 4.7 kÎ© pull-up resistors to 3.3V on SDA (GPIO4) and SCL (GPIO5).
3. **Piezo Buzzer Subsystem:** Driven via an NPN transistor switch connected to GPIO12 (D6). Firmware enforces `BUZZER_IDLE_LEVEL HIGH` to suppress quiescent current draw and eliminate speaker pop on startup.
4. **Capacitive Touch Subsystem:** TTP223 module mounted inside top lid, configured in momentary active-high mode. Debounced in firmware across a 30 ms software sliding window.
5. **Battery Telemetry Subsystem (A0):** Connected to a precision 100 kÎ© / 220 kÎ© voltage divider scaling 4.20V down to 0.94V. Firmware maintains `BATTERY_ADC_ENABLED = false` to prevent erroneous reporting until physical calibration.

---

## 4. Complete MQTT Topic Contract & JSON Schemas

All communication between the Android Companion App, the Python AI Engine, and the ESP8266 Firmware conforms strictly to the schemas below.

```
+-------------------------------------------------------------------------------------------------------------------------+
| Topic Contract Summary Table                                                                                            |
+--------------------------------+---------------+-----+--------+---------------------------------------------------------+
| Topic Identifier               | Direction     | QoS | Retain | Function / Purpose                                      |
+--------------------------------+---------------+-----+--------+---------------------------------------------------------+
| deskbot/posture/live           | AI/App -> FW  | 0   | false  | Live ergonomics & focus score telemetry (1-10 Hz)       |
| deskbot/notifications/stream   | App -> FW     | 0   | false  | Forwarded WhatsApp notification preview (transient)     |
| deskbot/tasks/sync             | App -> FW     | 1   | true   | Active task board state synchronization (max 6 items)   |
| deskbot/timetable/sync         | App -> FW     | 1   | true   | Class / routine timetable synchronization (max 10 items)|
| deskbot/device/state           | FW -> App     | 0   | false  | Firmware diagnostic heartbeat (published every 300s)    |
| deskbot/device/water_ack       | FW -> App     | 1   | false  | Touch sensor hydration acknowledgment event             |
| deskbot/device/events          | FW -> App     | 1   | false  | Asynchronous hardware alerts (missed water, eye break)  |
| deskbot/device/cmd             | App -> FW     | 1   | false  | Remote commands (contrast, reboot, OTA trigger)         |
| deskbot/settings/dnd           | App -> FW     | 1   | true   | Do-Not-Disturb audio mute toggle                        |
| deskbot/settings/intervals     | App -> FW     | 1   | true   | User-configured break intervals (eye care, hydration)   |
+--------------------------------+---------------+-----+--------+---------------------------------------------------------+
```

### 4.1 Live Posture Telemetry
- **Topic:** `deskbot/posture/live`
- **Direction:** Python AI Engine / Android App â†’ ESP8266 Firmware
- **QoS:** 0 | **Retain:** `false`
- **Payload Schema:**
```json
{
  "posture": "GOOD_POSTURE",
  "focusScore": 92
}
```
- **Validation Rules:**
  - `posture` must be one of: `"GOOD_POSTURE"`, `"SLOUCHING"`, `"FORWARD_HEAD"`, `"AWAY"`, `"PHONE_DISTRACTION"`.
  - `focusScore` is an integer `0..100`.

### 4.2 Live Notification Stream
- **Topic:** `deskbot/notifications/stream`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 0 | **Retain:** `false` (Strict zero-backlog guarantee)
- **Payload Schema:**
```json
{
  "source": "WhatsApp",
  "sender": "Mom",
  "msg": "Dinner is ready! Please come down.",
  "ts": 1795370100
}
```
- **Validation Rules:**
  - `source`: String, max 11 ASCII characters (e.g., `"WhatsApp"` or `"WhatsAppBiz"`).
  - `sender`: String, 1â€“15 ASCII characters (enforced by `AsciiSanitizer`). Non-ASCII characters replaced with `?` or overridden with custom user nicknames.
  - `msg`: String, max 38 ASCII characters. Longer messages are truncated with `...`. When masked by privacy settings, payload defaults to `"New message"`.
  - `ts`: Long integer representing POSIX epoch timestamp in seconds. The firmware discards packets older than 90 seconds.

### 4.3 Task Board Synchronization
- **Topic:** `deskbot/tasks/sync`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 1 | **Retain:** `true`
- **Normal Payload Schema (Max 6 tasks):**
```json
{
  "tasks": [
    {
      "title": "Review Chapter 4",
      "category": "STUDY",
      "done": false
    },
    {
      "title": "Lab Manual Sign",
      "category": "URGENT",
      "done": true
    }
  ]
}
```
- **Clear Payload Schema (When all tasks removed):**
```json
{
  "clear": true
}
```
- **Validation Rules:**
  - Array length must not exceed 6 elements. Excess elements are discarded by firmware.
  - `title`: String, maximum 23 ASCII characters.
  - `category`: String, maximum 7 ASCII characters.
  - `done`: Boolean flag.

### 4.4 Timetable Schedule Synchronization
- **Topic:** `deskbot/timetable/sync`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 1 | **Retain:** `true`
- **Normal Payload Schema (Max 10 events):**
```json
{
  "clear": false,
  "events": [
    {
      "day": -1,
      "hour": 9,
      "minute": 15,
      "title": "IoT Lecture (LH-3)"
    },
    {
      "day": 1,
      "hour": 14,
      "minute": 0,
      "title": "Project Review 1"
    }
  ]
}
```
- **Clear Payload Schema:**
```json
{
  "clear": true,
  "events": []
}
```
- **Validation Rules:**
  - Array length must not exceed 10 elements.
  - `day`: Integer `-1` (daily recurring event) or `0..6` (`0 = Sunday, 1 = Monday, ..., 6 = Saturday`).
  - `hour`: Integer `0..23`.
  - `minute`: Integer `0..59`.
  - `title`: String, maximum 21 ASCII characters.

### 4.5 Device Diagnostic State Heartbeat
- **Topic:** `deskbot/device/state`
- **Direction:** ESP8266 Firmware â†’ Android App
- **QoS:** 0 | **Retain:** `false` (Published periodically every 300 seconds)
- **Payload Schema:**
```json
{
  "fw": "4.5",
  "bat": 85,
  "dnd": false,
  "buzzer": true,
  "rssi": -62,
  "fresh": true,
  "heap": 24890,
  "rst": "External System"
}
```

### 4.6 Touch Hydration Acknowledgment
- **Topic:** `deskbot/device/water_ack`
- **Direction:** ESP8266 Firmware â†’ Android App
- **QoS:** 1 | **Retain:** `false`
- **Payload Schema:**
```json
{
  "ack": true,
  "event": "WATER_DRANK",
  "source": "capacitive_touch",
  "timestamp": 1795370125,
  "ts": 1795370125
}
```

### 4.7 Hardware Telemetry Alerts
- **Topic:** `deskbot/device/events`
- **Direction:** ESP8266 Firmware â†’ Android App
- **QoS:** 1 | **Retain:** `false`
- **Payload Schema:**
```json
{
  "v": 1,
  "event": "WATER_REMINDER",
  "ts": 1795370100
}
```
- Valid `event` tokens: `"WATER_REMINDER"`, `"WATER_MISSED"`.

### 4.8 Remote Device Commands
- **Topic:** `deskbot/device/cmd`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 1 | **Retain:** `false`
- **Payload Schema:**
```json
{
  "cmd": "contrast_high"
}
```
- Valid `cmd` tokens: `"contrast_high"`, `"contrast_low"`, `"water_reminder"`, `"reboot"`, `"ota"`.

### 4.9 Do-Not-Disturb Configuration
- **Topic:** `deskbot/settings/dnd`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 1 | **Retain:** `true`
- **Payload Schema:**
```json
{
  "dnd": true
}
```

### 4.10 Break Cadence Configuration
- **Topic:** `deskbot/settings/intervals`
- **Direction:** Android App â†’ ESP8266 Firmware
- **QoS:** 1 | **Retain:** `true`
- **Payload Schema:**
```json
{
  "eyeIntervalMin": 20,
  "waterIntervalMin": 45,
  "buzzerEnabled": true
}
```

---

## 5. Android Companion App Architecture (Room v9 & Tactile Dot Matrix)

The Android companion application is structured using Modern Android Architecture (Jetpack Compose, Kotlin Coroutines, Flow, Room Database v9, and Jetpack DataStore).

```
app/src/main/java/com/deskbot/os/
â”œâ”€â”€ MainActivity.kt                     # Root Compose entrypoint, 4-tab scaffold, navigation
â”œâ”€â”€ MqttManager.kt                      # AWS IoT SDK wrapper, SigV4 credentials, heartbeat, QoS 0
â”œâ”€â”€ service/
â”‚   â””â”€â”€ DeskBotNotificationListener.kt  # Play Store-compliant WhatsApp bridge & anti-backlog engine
â”œâ”€â”€ data/
â”‚   â”œâ”€â”€ ConsentManager.kt               # Jetpack DataStore preferences (allowlist mode, DND, privacy)
â”‚   â”œâ”€â”€ DeskBotDatabase.kt              # Room Database v9 (MIGRATION_8_9 schema upgrades)
â”‚   â”œâ”€â”€ FilterEntities.kt               # Room entities: AllowedConversationEntity, DiscoveredChatEntity
â”‚   â”œâ”€â”€ FilterDao.kt                    # Data Access Object for allowlist, nicknames, muting
â”‚   â”œâ”€â”€ PostureEntities.kt              # Room entities for posture telemetry & daily summary reports
â”‚   â”œâ”€â”€ PostureDao.kt                   # DAO for historical aggregations and compliance statistics
â”‚   â”œâ”€â”€ AppBlockingRule.kt              # Daily focus budget rules per package (Room v9)
â”‚   â””â”€â”€ AppLimitBreakEvent.kt           # Focus budget breach audit log (Room v9)
â”œâ”€â”€ work/
â”‚   â””â”€â”€ AppBudgetTrackingWorker.kt      # UsageStatsManager budget monitor -> BreathingOverlayService
â””â”€â”€ ui/
    â”œâ”€â”€ DotMatrixTheme.kt               # Pure #000000, #00F0FF accent, monospace telemetry, 4dp grid, haptics
    â”œâ”€â”€ OledPreviewCard.kt              # Pixel-exact 128x64 Canvas matrix (5x7 glyphs, Crossfade, pixel grid)
    â”œâ”€â”€ HomeScreen.kt                   # Posture hero, eye/water tiles, Top-3 Apps card, bridge row, latency pill
    â”œâ”€â”€ TopThreeAppsCard.kt             # Tactile Top-3 Apps Used & daily focus budget editor (UsageStatsManager)
    â”œâ”€â”€ BridgeScreen.kt                 # Progressive ONLY MY CHATS | ALL CHATS, nickname sheet, OLED Test Sender
    â”œâ”€â”€ DeskScreen.kt                   # Segmented TASKS (max 6) | TIMETABLE (max 10) sync with monotonic rev
    â”œâ”€â”€ ReportScreen.kt                 # TODAY | 7 DAYS posture, app budget breaks, latency & Intent export
    â””â”€â”€ OnboardingAndSettings.kt        # 3-step privacy disclosure, OTA window trigger, pixel grid toggle
```

### 5.1 Tactile Dot Matrix & Adaptive Theme System (`DotMatrixTheme.kt`)
- **Dark & Light Theme Modes (`ThemeMode.DARK` / `ThemeMode.LIGHT`):**
  - Persisted via `SettingsManager` DataStore (default `DARK`) and toggleable from `SettingsBottomSheet` (`APPEARANCE`).
  - **Dark Palette:** Deep Slate (`#0A0D11`), Card (`#10151B`), Raised (`#151C24`), Electric Cyan (`#00F0FF`), Accent Tint (`#0A3B40`), Hairlines (`#1E2630` / `#2B3644`).
  - **Light Palette:** Soft Slate (`#F4F6F9`), Card (`#FFFFFF`), Raised (`#EBEFF5`), High-Contrast Teal (`#007A8C`), Accent Tint (`#E0F4F7`), Hairlines (`#DCE2EA` / `#C2CBD6`).
  - **Status Indicators:** Success (`#A3E635` / `#2E7D32`), Warning / Standalone (`#FBBF24` / `#B45309`), Error / Penalty (`#FF6B6B` / `#C62828`).
  - **Fixed Hardware OLED:** `OledPreviewCard` always renders with a dark `#12151A` bezel, `#0A0D11` screen, and `#EAF6FF` lit pixels in both Dark and Light modes.
- **Typography & Restraint:**
  - `DotNumeral`, `DotWordmark`, `OledPreviewCard`, and hero segmented dot indicators are reserved for hardware previews, hero focus/score numerals, and brand accents.
  - `TelemetryHero` & `TelemetryValue` use `FontFamily.Monospace` (`tnum`) for numerical alignment; `SectionTitle`, `ChipLabel`, `RowTitle`, `RowMeta`, and body copy use clean `FontFamily.SansSerif` for calm, uncluttered readability.
- **Layout Geometry:**
  - Strict 4dp metric grid: 16dp outer screen margin, 16dp card padding, 12dp card gap, 24dp section spacing, 56dp list rows, 32dp tag chips, 52dp primary action buttons.
  - Zero elevation drop-shadows; tactile surface separation achieved entirely via 1dp hairlines and contrast steps.

### 5.2 Pixel-Exact 128Ã—64 OLED Preview Card (`OledPreviewCard.kt`)
- Renders an authentic SH1106 OLED matrix representation within an embedded canvas container.
- Employs a 5Ã—7 binary dot font matrix with 1px horizontal and vertical inter-pixel spacing (cell pitch: 6Ã—8 pixels).
- Accurately renders:
  1. Top status line with sender nickname (truncated at 15 characters).
  2. Horizontal hairline divider.
  3. Two-line wrapped notification text body (up to 20 characters per line).
  4. Real-time per-keystroke preview while editing custom display names inside bottom sheets.
  5. Amber warning highlight and `?` glyph rendering when emoji or unmapped non-ASCII characters are detected without an assigned nickname.
  6. Automatic 40% alpha dimming and `"ROBOT OFFLINE"` status banner when MQTT connectivity is inactive.

### 5.3 Play Store-Compliant WhatsApp Bridge Engine (`DeskBotNotificationListener.kt`)
- **Zero Sensitive Permissions:** The application operates without requesting `READ_CONTACTS`, `READ_CALL_LOG`, or `READ_PHONE_STATE`.
- **Prominent User Disclosure:** Prior to launching the Android system notification access settings, the application presents an interactive multi-step disclosure explaining the local data processing lifecycle.
- **Anti-Backlog Dispatch Pipeline:**
  ```
  Notification Posted -> Package WhatsApp? -> liveMode Active? -> Timestamp Fresh (<90s)?
         |                      |                     |                     |
         v No                   v No                  v No                  v No
      [Discard]              [Discard]             [Discard]             [Discard]
         |
         +--> Deduplicated? -> Policy Check (ONLY_MY_CHATS vs ALL_CHATS) -> Muted?
                     |                              |                          |
                     v Yes                          v Match                    v Yes
                  [Discard]                 [Sanitize & Format]            [Discard]
                                                    |
                                                    v
                                    [MQTT QoS 0 Publish (No Backlog)]
  ```
- **Progressive Allowlist Architecture:**
  - `ONLY MY CHATS` Mode: Messages are forwarded exclusively if the sender matches an active entry in `allowed_conversations` (supporting `EXACT`, `CONTAINS`, `STARTS_WITH`, and `REGEX` patterns).
  - `ALL CHATS` Mode: First-time switch displays a mandatory confirmation bottom sheet (`"Forward every chat?"`). Allows all incoming WhatsApp messages while continuing to respect individually muted chats and applying saved ASCII nicknames.
- **Deduplication & Heartbeat:** In-memory â‰¤3s burst duplicate suppression (`NotificationBridgePolicy.isDuplicateWithinWindow`), 65s repeat-payload cooldown (`isWithinRepeatCooldown`), `FLAG_ONGOING_EVENT | FLAG_NO_CLEAR` + WhatsApp status boilerplate filtering (`"checking for new messages"`, `"whatsapp web is currently active"`, `"tap for more info"`), group-summary filtering, 90s freshness (`id` + `ts` + `ageS <= 90`), and ~60s `{"listener":true}` heartbeat.

### 5.4 Top-3 Apps Used & Play-Safe Guided Breathing Pause (`TopThreeAppsCard.kt`, `AppBudgetTrackingWorker.kt`, `BreathingOverlayService.kt`)
- **On-Device Usage Telemetry:** Queries `UsageStatsManager` (`queryAndAggregateUsageStats` + `queryEvents` over a 10-minute active session window), filters out launchers/system UI/input methods/self, and ranks the top 3 apps used today.
- **Configurable Daily Budgets & Reliable Overlay Trigger:** Users tap any of the top 3 apps on `HOME` to set a daily focus budget (`AppBlockingRule` in Room v9). When `AppLimitEvaluator` detects an active foreground violation, `AppBudgetTrackingWorker` launches `BreathingOverlayService` via `ContextCompat.startForegroundService()` (`foregroundServiceType="dataSync"`, avoiding Android 8â€“15 background `startService()` restrictions) and logs an `AppLimitBreakEvent` surfaced in `REPORT`.
- **Play-Safe Guided Breathing UI:** Tactile Dot Matrix overlay (`FLAG_NOT_TOUCH_MODAL`, unobstructed system back/home/calls) with violation context banner, selectable `4-4-4-4 BOX` / `4-4-6 CALM` patterns (`BreathingExerciseEngine`), `INHALE` / `HOLD` / `EXHALE` / `REST` phases, cycle progress, optional haptic/sound cues, `DONE BREATHING` / `SNOOZE 2M` / `DISMISS` actions, plus a `TRY BREATHING` manual preview trigger on `HOME`.
- **Play Store Compliance:** Gated behind `UsageAccessConsentDisclosureDialog` (`PACKAGE_USAGE_STATS`) and `Settings.canDrawOverlays()` with zero external transmission and zero `READ_CONTACTS`.

### 5.5 Non-Negotiable System Invariants
- **Firmware v4.5 Contract:** Monotonic `rev` on tasks, timetable, and settings syncs; max 6 tasks, max 10 timetable slots, 1â€“15 char ASCII display labels; dual-path LAN UDP (`4210`) + AWS IoT MQTT/TLS (`8883`).
- **Uncalibrated Battery Gate:** `BATTERY_ADC_CALIBRATED = false` (`batCalibrated: false`) enforces `--` on SH1106 OLED and Android HUD/Settings until the hardware voltage divider is calibrated.
- **Zero-Storage Privacy:** Zero chat/message history stored in Room or SharedPreferences; zero `READ_CONTACTS`.

### 5.6 Offline 2000 mAh LiPo Battery Calibration & OCV Estimation Protocol
- **Default Safety Gate:** Keep `BATTERY_ADC_CALIBRATED = false` (`batCalibrated: false`, `--` on SH1106 OLED and Android HUD/Settings) until bench validation passes.
- **Calibration State Machine:** `UNCALIBRATED` â†’ `CALIBRATING` â†’ `CALIBRATED` â†’ `FAULT` (entered on out-of-range/invalid divider readings, reverting display to `--`).
- **Quiet-Period Load-Sag Recheck:** `NORMAL` â†’ `LOW_VOLTAGE_SUSPECTED` â†’ `RECHECK` (during quiet RF/OLED/buzzer window) â†’ `LOW_BATTERY_WARNING` so transient buzzer, OLED, or Wi-Fi TX current spikes never trigger false low-battery alarms.
- **Two-Stage Characterization:**
  - **Stage 1 (ADC Transfer Fit):** Offline DC bench supply + DMM (`V_bat` vs. `A0` raw ADC) linear fit and independent validation, avoiding ESP8266 5 ms `analogRead()` caching and Wi-Fi modem-sleep ADC reference shifts.
  - **Stage 2 (2000 mAh Cell OCV-to-SoC):** Rested open-circuit voltage (OCV) vs. state-of-charge (SoC) lookup table using actual cell capacity; no coulomb counting or EKF without dedicated current-sensing hardware.
- **6-Item Viva Evidence Checklist:**
  1. `A0` resistor-divider schematic diagram & tolerance analysis.
  2. DMM voltage vs. raw ADC calibration table.
  3. OCV relaxation curve after load removal.
  4. Rested OCV-to-SoC lookup table (2000 mAh cell).
  5. Active-load vs. quiet-period load-sag comparison log.
  6. Independent validation Voltage & SoC Mean Absolute Error (MAE).

### 5.7 DeskBot OS v2.0 Upgrade (Room v10, Operator Profiles & Remote AI Delay Sync)
- **Room v9 -> v10 Additive Migration:** Replaced `fallbackToDestructiveMigration()` with `MIGRATION_9_10`, adding `OperatorProfileEntity` (default `"Om Kasvala"`), `ProfileAliasEntity`, `AiSessionLogEntity` (`UNIQUE(deviceId, sourceRecordId)`), `PendingOperationEntity`, and `profileId` / `isSample` columns. `SampleDataSeeder` is gated to `BuildConfig.DEBUG` one-time empty-table seeding.
- **Analytics Ingestion & 45-Day Retention:** Android subscribes to `deskbot/analytics/sync` (QoS 1), normalizes Python UTC timestamps, matches operator profiles/aliases, and inserts via `INSERT OR IGNORE`; `DataRetentionWorker` retains `ai_session_logs` for 45 days.
- **Remote AI Delay Sync (`deskbot/ai/delays/*`):** `deskbot/ai/delays/set` (QoS 1, non-retained), `deskbot/ai/delays/ack` (QoS 1), and `deskbot/ai/delays/state` (QoS 1, retained) allow `SettingsBottomSheet` (`AI DETECTION` steppers `1..300s`) to update `01_AI_Engine/deskbot_config.json` atomically (`tempfile` + `os.replace`) and apply on the main HUD thread.
- **Dot-Matrix UI v2.0 & Dead-Code Cleanup:** Added `DotNumeral`, `DotWordmark`, `DotTabIcon`, `DotSegmentedBar`, `[OM]` `ProfileSwitcherSheet`, `TODAY | 7D | 30D` `HeatStrip` in `ReportScreen`, hardware-only `HW SYNC` hydration tile on `HOME`, single `LazyColumn` `DESK` scrolling, `0.58f` minimum ring scale on Breathing Overlay, and removed unwired legacy composables (`DailySummaryReportScreen.kt`, `DeskTimetableManagerCard.kt`, `WhatsAppNicknameManagerModal.kt`).

---

## 6. Comprehensive 11-Week Execution Roadmap (Nov 30, 2026 â€“ Feb 13, 2027)

To guide the final semester through Project Review 2, Guide Sign-off, Report Submission, and the Final Defense Viva, the following 11-week master execution plan is established:

```
2026                               2027
Nov 30          Dec 21             Jan 11          Jan 25          Feb 10   Feb 13
  |---------------|------------------|---------------|---------------|--------|
  W1-W3: Hardware W4-W5: Network     W6-W7: PCB &    W8-W9: Review 2 W10-W11:
  & LiPo Calibration & App Polish    Enclosure Final & Thesis Prep   Viva Voce
```

### Week 1 (November 30 â€“ December 6, 2026): Review 1 Debrief & A0 Battery ADC Calibration
- Review 1 panel debrief; document faculty feedback regarding hardware aesthetics and mobile UX.
- Construct the 100 kÎ© / 220 kÎ© precision resistor voltage divider on the analog pin (A0).
- Perform two-point ADC calibration using a bench power supply:
  - Step voltage from 3.20V to 4.20V in 0.10V increments; record raw 10-bit integer ADC values.
  - Update `ADC_EMPTY_RAW` (520) and `ADC_FULL_RAW` (740) in `DeskBot_Final.ino`.
  - Toggle `BATTERY_ADC_ENABLED = true` and verify battery percentage telemetry over `deskbot/device/state`.

### Week 2 (December 7 â€“ December 13, 2026): Power Consumption Profiling & Battery Endurance
- Measure current consumption across operating states using a digital multimeter / Nordic Power Profiler:
  - Active Display + Wi-Fi Connected: ~85â€“110 mA.
  - OLED Dimmed (40/255 contrast): ~65 mA.
  - Wi-Fi Modem-Sleep Mode: ~28â€“35 mA.
- Calculate battery runtime on a 2000 mAh LiPo cell (target: 14+ hours of continuous desk presence).
- Optimize LittleFS flash wear-leveling to minimize unnecessary write cycles during task updates.

### Week 3 (December 14 â€“ December 20, 2026): Posture Model Field Validation & Lighting Stress Test
- Conduct ergonomics detection field trials with 10 student volunteers across varying lighting (natural sunlight, fluorescent, low-light desk lamp).
- Benchmark accuracy of the hybrid model (RandomForest vs. Spine Ratio safeguard); record false-positive rates for slouching and phone distraction.
- Fine-tune ear-to-shoulder displacement threshold constants in `01_AI_Engine/core_posture.py`.

### Week 4 (December 21 â€“ December 27, 2026): Network Resilience & Dual-Path Fallback Benchmarking
- Benchmark latency and packet delivery rate:
  - LAN UDP port `4210` local path vs. AWS IoT Core MQTT over TLS `8883`.
  - Simulate router congestion and Internet WAN disconnects.
  - Validate that the ESP8266 seamlessly switches between LAN UDP and AWS MQTT without UI locking or buzzer stutter.

### Week 5 (December 28, 2026 â€“ January 3, 2027): Android Companion App Stress Testing & Doze Optimization
- Test the Android Notification Bridge under extended Android Doze Mode and standby conditions.
- Verify that Room Database v9 migrations execute flawlessly from clean installs and historical v8 schemas.
- Execute unit test suite (`FirmwareContractSyncTest.kt`) to ensure all 15/15 unit tests remain green.

### Week 6 (January 4 â€“ January 10, 2027): Custom PCB Layout & Schematic Capture
- Transition circuit from prototype protoboard to a custom printed circuit board (PCB) designed in EasyEDA / KiCad.
- Schematic components: ESP8266-12F module, TP4056 USB-C LiPo charge controller, AMS1117-3.3 voltage regulator, buzzer driver transistor, capacitive touch sensor header, and I2C pull-ups.
- Generate Gerber files and bill of materials (BOM).

### Week 7 (January 11 â€“ January 17, 2027): Hardware Enclosure Revision 2 (3D Printing & Assembly)
- Design Enclosure v2 in Fusion 360:
  - Internal mounting clips for the custom PCB and 2000 mAh LiPo battery.
  - Acoustic resonance chamber for the passive buzzer to enhance tone clarity without volume clipping.
  - Chamfered bezel framing the SH1106 OLED display matching the mobile app's Dot Matrix aesthetic.
- 3D print final enclosure using matte black PLA with 0.16 mm layer height.

### Week 8 (January 18 â€“ January 24, 2027): Project Review 2 Presentation & Interim Sign-Off
- Present full physical and software system before the ICT Department Project Committee:
  - Live posture detection with real-time HUD and desk robot reaction.
  - Live WhatsApp notification forwarding with OLED matrix preview and custom display names.
  - Tactile Dot Matrix Android UI demo and 7-day report telemetry.
- Secure Project Review 2 interim guide sign-off.

### Week 9 (January 25 â€“ January 31, 2027): Comprehensive IEEE Capstone Thesis Drafting
- Compile complete IEEE-compliant Capstone Thesis:
  - Chapter 1: Introduction, Problem Formulation & Clinical Context of Ergonomic Disorders.
  - Chapter 2: Literature Review on Computer Vision Ergonomics & IoT Wellness Companions.
  - Chapter 3: System Architecture, Cyber-Physical Hardware & Dual-Path Network Design.
  - Chapter 4: Computer Vision Pipeline, 38k Sample Dataset & Spine Ratio Safeguard.
  - Chapter 5: Android Mobile OS Architecture, Room v9 & Privacy-Preserving Notification Bridge.
  - Chapter 6: Experimental Results, Latency Benchmarks, Power Analysis & Compliance Metrics.
  - Chapter 7: Conclusion & Future Scope.
- **Guide Final Approval Milestone:** Complete thesis review and formal guide approval by **January 29, 2027**.

### Week 10 (February 1 â€“ February 7, 2027): Final Report Submission & Defense Rehearsal
- **Formal Thesis Submission:** Submit final hardbound copies and digital archives to Marwadi University ICT Department by **February 1, 2027**.
- Prepare high-resolution presentation slides and live demonstration fallback videos.
- Conduct simulated viva defense sessions covering architecture trade-offs, security considerations, and edge cases.

### Week 11 (February 8 â€“ February 13, 2027): Final Project Viva Voce & Demonstration
- Defend the DeskBot OS Capstone Project before the External Board of Examiners (**February 10â€“13, 2027**).
- Deliver live system demonstration showcasing physical robot response, real-time computer vision inference, and Android companion control.
- Conclude degree requirement for B.Tech. ICT Semester 8 (`01CT3801`).

---

## 7. Verification, Quality Assurance & Risk Register

```
====================================================================================================
TEST EXECUTION REPORT: com.deskbot.os.FirmwareContractSyncTest
DATE: December 9, 2026 | BUILD STATUS: SUCCESSFUL (:app:assembleDebug) | PASS RATE: 35 / 35 (100%)
====================================================================================================
```

- **Unit Test Coverage (`FirmwareContractSyncTest.kt`):** 35/35 passing (`0` failed, `0` skipped), covering ASCII sanitization, 1â€“15 char display labels, monotonic `rev`, task (max 6) & timetable (max 10) JSON contracts, uncalibrated battery (`batCalibrated: false`) & OTA payloads, 3s burst deduplication, 65s repeat-payload cooldown, WhatsApp status boilerplate filtering, `ONLY_MY_CHATS` vs `ALL_CHATS` policy, zero message storage, Top-3 Apps filtering/sorting (`AppUsageHelper`), guided breathing phase/cycle math (`BreathingExerciseEngine`), and limit-violation trigger rules (`AppLimitEvaluator`).
- **Debug APK Output:** `03_Android_App/app/build/outputs/apk/debug/app-debug.apk` (`BUILD SUCCESSFUL`).

### Open Action Register (Ahead of Review 2 & Final Viva)
- **`[Fix Now]`**:
  - Replace deprecated `Icons.Filled.KeyboardArrowRight` in `HomeScreen.kt` with `Icons.AutoMirrored.Filled.KeyboardArrowRight` (cosmetic lint warning).
  - Verify `TopThreeAppsDotMatrixCard` live polling and `BreathingOverlayService` takeover on physical Android 15 device after granting `PACKAGE_USAGE_STATS` and `SYSTEM_ALERT_WINDOW`.
- **`[Keep Gated Until Hardware/PCB]`**:
  - `BATTERY_ADC_CALIBRATED = false` (`batCalibrated: false`, `--` on OLED and Android HUD/Settings) until the 100 kÎ© / 220 kÎ© voltage divider on `A0` is wired and two-point calibrated on the custom PCB.
- **`[Measure for Viva]`**:
  - Dual-path transport latency benchmarks: LAN UDP (`port 4210`) vs. AWS IoT Core MQTT/TLS (`port 8883`) under Wi-Fi congestion.
  - ESP8266 current draw across active OLED (`85â€“110 mA`), dimmed OLED (`~65 mA`), and modem-sleep (`28â€“35 mA`) on 2000 mAh LiPo.
  - 10-volunteer posture classification accuracy across lighting conditions (`core_posture.py` RF/MLP + Spine Ratio safeguard).

*Author: Om Kasvala â€” Marwadi University ICT Department â€” DeskBot OS Capstone Project*

---

## 10. Python Vision HUD v3.8 â€” Verified Runtime Benchmarks & Architecture (Dec 2026)

* **Measured Memory (Working Set / Peak):** 403.6 MB at 6s warmup (404.6 MB peak), rising to 478.6 MB active (478.6 MB peak) and 473.2 MB paused (479.8 MB peak), releasing cleanly on exit.
* **Measured CPU Activity:** Cumulative CPU time moved from 4.86s (6s warmup) to 11.73s (+10s active run, ~6.87s CPU delta) and 30.11s after pause/wait intervals.
* **HUD Design & Scope:** Compact 860x540 canvas (640x540 aspect-preserving camera panel + 220px dark sidebar) with PAUSE AI ([P]), SYNC, STATS, DELAYS, two-click EXIT, toast feedback, and [D] debug toggle; profile/user management and extended app controls belong in the Android companion app (com.deskbot.os).
* **Preserved Contracts:** deskbot/posture/live (QoS 0), deskbot/analytics/sync (QoS 1 + PUBACK before marking synced_to_cloud = 1), LAN UDP port 4210, deskbot_config.json, and session_logs.

---

## 10. Python Vision HUD v3.8 â€” Verified Runtime Benchmarks & Architecture

* **Working Set RAM (PID 11144):** 405.5 MB warmup, 470.8 MB active (BALANCED +10s), 411.5 MB in ECO BG, and 345.4 MB when PAUSED (PeakMB 484.2 MB), releasing cleanly on exit.
* **Private Bytes & CPU Time:** PrivateMB reached 1238.2 MB under active vision/runtime load; cumulative CPU_Sec measured 4.48s (warmup), 11.41s (BALANCED +10s), 85.08s (ECO BG sample), and 96.59s (PAUSED sample).
* **Controls & Modes:** Compact 860x540 canvas (640x540 aspect-preserving camera + 220px sidebar) with PAUSE AI ([P]), SYNC, MODE ([M] toggling BALANCED and ECO BG), DELAYS, and two-click EXIT.
* **Preserved Interfaces:** deskbot/posture/live (QoS 0), deskbot/analytics/sync (QoS 1 + PUBACK before marking synced_to_cloud = 1), LAN UDP port 4210, deskbot_config.json, and session_logs.

---

## 10. HUD v3.8 & Standalone Executable Rollout (Dec 2026)

* **HUD & Mode Selection:** Compact 860x540 layout (640x540 aspect-preserving camera + 220px sidebar) with BALANCED and ECO BG ([M]), PAUSE AI ([P]), SYNC, DELAYS, and two-click EXIT.
* **Prior Python HUD Benchmark (PID 11144):** Working Set measured 405.5 MB warmup, 470.8 MB active (BALANCED +10s), 411.5 MB in ECO BG, and 345.4 MB paused (PeakMB 484.2 MB, PrivateMB 1238.2 MB), releasing cleanly on exit.
* **Standalone Executable:** Built with PyInstaller (--onedir, --windowed) as DeskBot_HUD.exe with sys.executable path support and external models/, certs/, deskbot_config.json, and MediaPipe assets.
* **Preserved Contracts:** deskbot/posture/live (QoS 0), deskbot/analytics/sync (QoS 1 + PUBACK before setting synced_to_cloud = 1), LAN UDP port 4210, deskbot_config.json, and session_logs.

<!-- HARDWARE_COMPONENTS_VERIFIED_START -->
## Verified Prototype Hardware Inventory & Custom PCB Baseline

| Subsystem | Current Prototype Component | Custom PCB Target | Electrical & Pinout Notes |
| :--- | :--- | :--- | :--- |
| **Microcontroller** | **NodeMCU ESP8266** (4 MB flash, `4M1M` LittleFS layout) | Bare **ESP-12F** module | Keep boot-strapping pins (`GPIO0`, `GPIO2`, `GPIO15`, `EN`, `RST`) isolated from peripherals; expose 6-pin UART recovery header (`3V3, GND, TX, RX, GPIO0, RST`). |
| **Display** | **1.3" SH1106 128x64 I2C OLED** | **1.3" SH1106 128x64 I2C OLED** | Wired to `D2` (`GPIO4`, SDA) and `D1` (`GPIO5`, SCL) with `4.7 kOhm` pull-ups to `3.3 V`. |
| **Touch Input** | Capacitive touch sensor module | **TTP223-BA6** + 20 mm front copper pad | Wired to `D5` (`GPIO14`); single-tap logs hydration (`deskbot/device/water_ack`), hold toggles DND. |
| **Audio Alert** | Piezo buzzer | Transistor-driven buzzer (`S8050` / `2N7002`) | Wired to `D6` (`GPIO12`); silenced during flash writes (`audioStop()`). |
| **Battery Cell** | **NovaBat 103450 2000 mAh** (`3.7 V` nominal, `7.4 Wh` LiPo pouch) | Protected **2000 mAh 1S LiPo** (`JST-PH 2.0 mm`) | Keep pouch insulated from sharp solder pins/perfboard edges; unified at `2000 mAh` across all specs. |
| **Charging & Power Path** | **HW-373 V1.2.1 4056** USB-C charger/protection module (`B+/B-`, `OUT+/OUT-`) | **BQ24074** or **MCP73871** power-path charger + `>= 600 mA` `3.3 V` regulator | Add `VBUS` / `PG` USB-present sense (`usb: true/false`) and `100 uF + 10 uF + 100 nF` decoupling near ESP8266. |
| **Battery Sense (`A0`)** | NodeMCU internal `220 kOhm / 100 kOhm` divider (`0-3.2 V`) + **100-150 kOhm series resistor** from `B+` | `360 kOhm` (top) / `100 kOhm` (bottom) 1% divider + `100 nF` cap | Maps `4.20 V` full charge safely under the `1.0 V` ESP8266EX `TOUT` ceiling; keep `BATTERY_ADC_CALIBRATED = false` until multimeter calibration completes. |
<!-- HARDWARE_COMPONENTS_VERIFIED_END -->
