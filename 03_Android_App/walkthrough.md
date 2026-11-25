# DeskBot OS — Tactile Dot Matrix UI & Firmware v4.5 Companion App Walkthrough

```
====================================================================================================
PROJECT:        DeskBot OS — Android Companion Application (03_Android_App)
DOCUMENT:       Tactile Dot Matrix UI Upgrade & Notification Bridge Verification Walkthrough
DATE:           November 25, 2026
TEST STATUS:    15/15 UNIT TESTS PASSING | DEBUG APK ASSEMBLE CLEAN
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
  [PASS] testAsciiSanitizer_BasicAscii_Unchanged
  [PASS] testAsciiSanitizer_NonAsciiCharacters_ReplacedWithQuestionMark
  [PASS] testAsciiSanitizer_Emojis_Stripped
  [PASS] testAsciiSanitizer_LengthTruncation_Enforced
  [PASS] testAsciiSanitizer_CustomNickname_OverridesSender
  [PASS] testMqttContract_TimetableSyncPayload_ValidJsonStructure
  [PASS] testMqttContract_TimetableSyncPayload_DayOfWeekValuesValid
  [PASS] testMqttContract_TimetableSyncPayload_ClearAllEventsStructure
  [PASS] testMqttContract_TasksSyncPayload_MaxLimitEnforced
  [PASS] testMqttContract_TasksSyncPayload_ClearAllTasksStructure
  [PASS] testNotificationBridgePolicy_OnlyMyChatsMode_AllowsOnlyMatches
  [PASS] testNotificationBridgePolicy_AllChatsMode_AllowsAllNonMuted
  [PASS] testNotificationBridgePolicy_AllChatsMode_RespectsMutedChats
  [PASS] testNotificationBridgePolicy_PatternMatchingModes_EvaluatedCorrectly
  [PASS] testNotificationBridgePolicy_AsciiSanitization_Integrated

BUILD SUCCESSFUL in 3s
15 tests completed, 0 failed, 0 skipped.
```

### 3.2 Binary Output
- **Debug APK Location:** `03_Android_App/app/build/outputs/apk/debug/app-debug.apk`
- **Build Status:** Verified compilation with zero warnings on Gradle 8.7 and JDK 17.
