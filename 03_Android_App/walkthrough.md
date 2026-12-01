# DeskBot OS — Tactile Dot Matrix UI & Firmware v4.5 Companion App Walkthrough

```
====================================================================================================
PROJECT:        DeskBot OS — Android Companion Application (03_Android_App)
DOCUMENT:       Tactile Dot Matrix UI Upgrade & Notification Bridge Verification Walkthrough
DATE:           December 2, 2026
TEST STATUS:    31/31 UNIT TESTS PASSING | DEBUG APK ASSEMBLE CLEAN
====================================================================================================
```

## Executive Summary
The DeskBot Android companion application (`03_Android_App`) has been completely overhauled from generic dark card layouts into a distinctive, hardware-matched **Tactile Dot Matrix** interface inspired by monochrome instrument panels (Nothing OS / teenage engineering). 

All updates maintain 100% backward and forward compatibility with the deployed **ESP8266 DeskBot Firmware v4.5** (`DeskBot_Final.ino`).

---

## 1. Tactile Dot Matrix Visual Design System (`DotMatrixTheme.kt`)

### 1.1 Aesthetic & Color Palette
- **Canvas:** Pitch Black (`#000000`).
- **Cards / Containers:** Carbon Black (`#0B0D10`).
- **Raised Elements / Sheets:** Slate Dark (`#12151A`).
- **Primary Accent:** Electric Cyan (`#00F0FF`).
- **Accent Container:** Deep Cyber Teal (`#0A3B40`).
- **1dp Hairlines:** Subtle Graphite (`#23272E`) and Active Slate (`#3A404A`).
- **Status Indicators:** Success (`#A3E635`), Warning / Standalone (`#FBBF24`), Critical / Slouch (`#F87171`).
- **Typography:** Display & telemetry headers utilize `FontFamily.Monospace` with `fontFeatureSettings = "tnum"` for fixed tabular number alignment. Body copy uses clean `FontFamily.SansSerif` for effortless readability of disclosures.
- **Metric Grid:** 4dp spacing grid (16dp margins, 16dp padding, 12dp card gaps, 24dp section gaps, 56dp list rows, 32dp chips, 52dp primary action buttons, 20dp card corners, 28dp bottom sheets). Zero elevation drop-shadows.

---

## 2. 4-Destination Text-First Navigation Architecture

The previous tab structure has been replaced by a clean 4-destination text-first bottom bar (`HOME`, `BRIDGE`, `DESK`, `REPORT`) featuring an active 6dp cyan dot indicator above each label:

```
+---------------------------------------------------------------+
|  DESKBOT              • ONLINE · FW 4.5                    [⚙] |
+---------------------------------------------------------------+
|                                                               |
|  [ HOME ]           [ BRIDGE ]          [ DESK ]    [ REPORT ] |
|     •                   -                  -            -     |
+---------------------------------------------------------------+
```

### 2.1 Tab 1: `HOME` Screen (`HomeScreen.kt`)
1. **Posture & Focus Hero Card:**
   - Large tabular focus score (`0..100`), current posture status (`GOOD_POSTURE`, `SLOUCHING`, `PHONE_DISTRACTION`), and visual dot-row indicator.
   - Live breathing animation on online chip (`0.6f..1.0f` alpha, respecting reduced motion).
2. **Compact Metric Tiles:**
   - Screen & Eye-Care cadence tile (current session length vs 20-min target).
   - Hydration streak counter with quick manual log (active only in standalone mode; disabled when physical robot acknowledges via capacitive touch).
3. **Next-Up Card:**
   - Displays the immediate upcoming timetable class slot and top pending task from the local database.
4. **Bridge Status Row:**
   - Displays real-time dispatch stats (`"LIVE · N forwarded today"`) with a direct jump shortcut into the `BRIDGE` tab.

---

### 2.2 Tab 2: `BRIDGE` Screen (`BridgeScreen.kt`)
The notification bridge is completely re-engineered for privacy, Google Play compliance, and hardware fidelity:

```
+---------------------------------------------------------------+
|                      SH1106 OLED PREVIEW                      |
|  +---------------------------------------------------------+  |
|  | Mom (Home)                          13:30               |  |
|  | ------------------------------------------------------- |  |
|  | Please pick up grocery on the way back home.            |  |
|  +---------------------------------------------------------+  |
|                                                               |
|  MASTER SWITCH: [ON]             STATUS: LIVE                 |
|  MODE:  [ ONLY MY CHATS ]    [ ALL CHATS ]                    |
|                                                               |
|  FORWARDED TODAY: 14 messages                                 |
|                                                               |
|  ALLOWED CHATS (3)                             [+ Add Custom] |
|  * Mom (Home)             -> Nickname: "Mom"          [MUTE]  |
|  * Project Review Group   -> Nickname: "Review Team"  [MUTE]  |
|  * Dr. Dave               -> Nickname: "Prof. Dave"   [MUTE]  |
+---------------------------------------------------------------+
```

1. **Pixel-Exact 128×64 OLED Preview Card (`OledPreviewCard.kt`):**
   - Custom Canvas reproducing the 128×64 SH1106 dot matrix using 5×7 binary dot glyphs with 1px pixel gaps.
   - Displays sender name (up to 15 characters), hairline divider, and 2-line wrapped message body (up to 20 chars per line).
   - Renders live per-keystroke text when editing nicknames in bottom sheets.
   - Highlights non-ASCII characters with an amber badge and `?` glyph warning when no nickname is defined.
   - Dims to 40% alpha when the companion is disconnected from MQTT.
2. **Progressive Allowlist (`ONLY MY CHATS` vs `ALL CHATS`):**
   - **`ONLY MY CHATS` (Default):** Forwards only explicitly allowlisted contacts or custom pattern matches (`EXACT`, `CONTAINS`, `STARTS_WITH`, `REGEX`).
   - **`ALL CHATS`:** First-time toggle prompts a modal confirmation sheet (`"Forward every chat?"`). All non-muted chats are forwarded, while user-defined nicknames and muted chat rules continue to be strictly enforced.
3. **Add / Edit Rule Bottom Sheet:**
   - Allows setting custom 1–15 character ASCII display nicknames.
   - Live interactive pattern tester showing match evaluation and OLED preview in real time.
4. **Play Store Privacy Compliance:**
   - Zero `READ_CONTACTS` runtime permission requests.
   - In-app consent disclosure before opening `BIND_NOTIFICATION_LISTENER_SERVICE`.
   - Baseline anti-backlog gating (`liveMode`): historical notifications in the shade are dropped on connect.
   - 90-second freshness window and 4-second deduplication filter.
   - Dispatches exclusively over `deskbot/notifications/stream` with `QoS 0` and `retain = false`.

---

### 2.3 Tab 3: `DESK` Screen (`DeskScreen.kt`)
Provides phone-managed synchronization for hardware LittleFS storage:
1. **Segmented Controller (`TASKS` | `TIMETABLE`):**
   - **Tasks Mode:** Supports up to 6 active tasks (`title <= 23` ASCII chars, `category <= 7` ASCII chars). Tracks completion checkmarks and pushes updates to `deskbot/tasks/sync` (with `{"clear": true}` when all items are cleared).
   - **Timetable Mode:** Supports up to 10 class schedule items (`day` `-1` for daily or `0..6`, `hour`, `minute`, `title <= 21` ASCII chars). Pushes updates to `deskbot/timetable/sync`.
2. **Bandwidth Optimization:**
   - All input changes are debounced by 500 ms before publishing to prevent MQTT spam.
   - Header displays live sync status (`"Synced"` / `"Offline · Will sync on reconnect"`).

---

### 2.4 Tab 4: `REPORT` Screen (`ReportScreen.kt`)
1. **Segmented Period Switch (`TODAY` | `7 DAYS`):**
   - Visualizes posture compliance percentage, total slouch alert count, good posture hours, and hydration streak.
2. **Ergonomic Nudge Cards:**
   - Actionable rule-based feedback (e.g., *"Elevate laptop screen 2 inches to reduce cervical strain"*).
3. **Zero Third-Party Chart Bloat:**
   - Custom lightweight Canvas bar gauges and dot matrix metric rows replace heavyweight plotting libraries.

---

## 3. Automated Verification & Test Results

The entire firmware contract and notification bridge logic are validated by the test suite `com.deskbot.os.FirmwareContractSyncTest`:

```bash
gradle.bat testDebugUnitTest assembleDebug
```

### 3.1 Unit Test Execution Log
```
com.deskbot.os.FirmwareContractSyncTest
  [PASS] testNotificationPolicy_patternMatchModes
  [PASS] testLiveNotificationPayload_matchesFirmwareContract
  [PASS] testNotificationPolicy_zeroMessageStorageGuaranteed
  [PASS] testNotificationPolicy_allChatsModePreservesNicknamesAndMutes
  [PASS] testAsciiSanitizer_usesCustomNicknameWhenProvided
  [PASS] testAsciiSanitizer_truncatesMessageTo38Chars
  [PASS] testTimetableSyncPayload_clearPayload
  [PASS] testAsciiSanitizer_normalizesAccentedLatin
  [PASS] testDeviceCmdPayload_otaTriggerCommand
  [PASS] testAsciiSanitizer_truncatesSenderTo15Chars
  [PASS] testAsciiSanitizer_stripsEmojisAndNonAscii
  [PASS] testTimetableSyncPayload_matchesFirmwareContract
  [PASS] testNotificationPolicy_onlyMyChatsMode
  [PASS] testDeviceHeartbeat_uncalibratedBatteryAndOtaPayload
  [PASS] testTasksSyncPayload_clearPayload
  [PASS] testTasksSyncPayload_matchesFirmwareContract
  [PASS] testAsciiSanitizer_normalizesSmartQuotesAndDashes
  [PASS] testAsciiSanitizer_fallbacksForEmptyOrBlank

BUILD SUCCESSFUL in 1m 7s
31 tests completed, 0 failed, 0 skipped.
```

### 3.2 Binary Output
- **Debug APK Location:** `03_Android_App/app/build/outputs/apk/debug/app-debug.apk`
- **Build Status:** Verified compilation with exit code 0 (`BUILD SUCCESSFUL in 48s`) on Gradle 8.7 and JDK 17.

---

## 4. Manual Firmware Flashing & Android Installation Steps

### 4.1 ESP8266 Firmware Build & Flash (`DeskBot_Final.ino`)
1. **Toolchain Requirements:**
   - Arduino IDE 2.x or Arduino CLI (`arduino-cli`).
   - Board Package: `esp8266 by ESP8266 Community` (v3.1.2 recommended).
   - Core Libraries: `Adafruit_SH110X`, `Adafruit_GFX`, `PubSubClient`, `ArduinoJson` (v6.x), `ArduinoOTA`, `LittleFS`.
2. **Board Configuration:**
   - Board: `NodeMCU 1.0 (ESP-12E Module)`
   - CPU Frequency: `80 MHz` (or `160 MHz`)
   - Flash Size: `4MB (FS:1MB OTA:~1019KB)` (Crucial: 2-bank flash layout ensures OTA safety and preserves LittleFS partitions)
   - Upload Speed: `921600` (or `115200` for baseline stability)
3. **Flashing Over USB / Serial:**
   - Connect NodeMCU via USB data cable to computer.
   - Select corresponding COM port.
   - Click **Upload** (or run `arduino-cli compile --fqbn esp8266:esp8266:nodemcuv2 ... && arduino-cli upload ...`).
4. **Flashing Over-the-Air (OTA):**
   - In Android App: Navigate to `Settings` sheet -> `DEVICE DIAGNOSTICS & OTA` -> tap `TRIGGER OTA UPDATE WINDOW (10 MIN)`.
   - NodeMCU receives command over MQTT, sets hostname to `deskbot`, and opens port 8266.
   - In Arduino IDE: Select network port `deskbot at <ip>` under Ports.
   - Click **Upload**. OLED displays `OTA FIRMWARE UPDATE` with live progress bar.
   - In case of network interruption or failure, NodeMCU displays `OTA FAILED: <reason>` and rolls back automatically, keeping current firmware v4.5 and LittleFS files intact!

### 4.2 Android APK Assemble & Installation (`03_Android_App`)
1. **Compilation:**
   ```bash
   cd "D:\Marwadi University (D)\DeskBot\03_Android_App"
   gradle.bat assembleDebug
   ```
2. **Installation to Connected Device:**
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
3. **Permissions & Onboarding:**
   - Launch DeskBot OS on Android device.
   - Follow the 3-step tactile onboarding flow.
   - Grant Notification Access for `DeskBot OS` in system settings.
   - Select preferred allowlist mode (`ONLY MY CHATS` recommended).
   - Real-time WhatsApp forwarding and bi-directional task/timetable sync are immediately active.

---

## 5. Companion App Polish & Telemetry Upgrades (Nov 30, 2026)

1. **Transport & Latency Telemetry (`MqttManager.kt`, `HomeScreen.kt`, `ReportScreen.kt`):**
   - Added `transportLabel` (`AWS 8883` / `RECONNECTING` / `OFFLINE`) and `transportLatencyMs` StateFlows measuring live QoS 0 publish round-trip timing.
   - Added a live transport + latency pill on `HomeScreen` and a `TRANSPORT` latency card + `EXPORT SUMMARY` (`Intent.ACTION_SEND`, zero DB writes) on `ReportScreen`.
2. **Tactile Dot Matrix & OLED Preview Polish (`DotMatrixTheme.kt`, `OledPreviewCard.kt`, `OnboardingAndSettings.kt`):**
   - Added `Modifier.dotMatrixHaptic` for tactile tap/long-press feedback.
   - Added `Crossfade` transitions between `OledPreviewScreen` modes (`STATUS`, `NOTIF`, `TASKS`, `TIMETABLE`, `OTA`) and a toggleable `OLED PIXEL GRID OVERLAY` in `SettingsBottomSheet`.
3. **WhatsApp Bridge Hardening & Live Test Sender (`DeskBotNotificationListener.kt`, `BridgeScreen.kt`):**
   - Added 3-second in-memory deduplication (`NotificationBridgePolicy.buildDedupKey` / `isDuplicateWithinWindow`) alongside the 90s freshness gate and group-summary filter.
   - Added an interactive **OLED TEST SENDER** card with 1–15 char ASCII sender and 38-char message preview + live QoS 0 dispatch.
4. **Desk Management Validation (`DeskScreen.kt`):**
   - Added live `title/23` and `category/7` character counters, inline max-length error styling, animated checkbox color transition, and `6/6 LIMIT REACHED` button state.
5. **Top-3 Apps Used & Focus Budgets (`TopThreeAppsCard.kt`, `AnalyticsViewModel.kt`, `ReportScreen.kt`):**
   - Restored Top-3 Apps Used into the Tactile Dot Matrix `HOME` screen using `UsageStatsManager` (`PACKAGE_USAGE_STATS`) and Room v9 (`AppBlockingRule`), with tap-to-edit daily budgets and `BreathingOverlayService` (`SYSTEM_ALERT_WINDOW`) prompt.
   - Wired `appLimitBreaks` into `AnalyticsViewModel` and `ReportScreen` (plus `EXPORT SUMMARY`).
6. **Verification (`FirmwareContractSyncTest.kt`):**
   - Verified **31/31 passing** unit tests (including `testTopThreeApps_filtersSystemAndSortsDescending`, 3s dedup, monotonic `rev`, 1–15 char labels, and 6-task/10-event limits) and clean `:app:assembleDebug`.
