# DeskBot OS — Complete Android Companion App (`com.deskbot.os`) & Ecosystem Audit

**Date:** December 9, 2026  
**Scope:** Detailed baseline audit of `03_Android_App` (`com.deskbot.os`) and its live integration contracts with `01_AI_Engine` (Python Vision HUD v3.8 / `DeskBot_HUD.exe`) and `02_Hardware_Firmware` (`DeskBot_Final.ino` v4.5). Read-only baseline; no app code or UI styling modified.

---

## 1. Preserved Existing System Contracts (Must Not Break)

Every new profile, analytics, or remote-delay feature must preserve these working contracts:
- **AI Engine (`01_AI_Engine`):** `deskbot/posture/live` (`QoS 0`, `{"posture": ..., "focusScore": ...}`), `deskbot/analytics/sync` (`QoS 1` + `PUBACK` before setting `synced_to_cloud = 1`), LAN UDP broadcast port `4210` (`255.255.255.255:4210`), `deskbot_config.json` (`ai_delays`: `slouch_delay`, `drowsy_delay`, `phone_delay`; `network`: `udp_port`, `cloud_heartbeat_sec`, `score_delta_threshold`), and SQLite `session_logs(id, user, timestamp, ai_state, synced_to_cloud)`.
- **ESP8266 OLED Firmware (`02_Hardware_Firmware` v4.5):** 128x64 pixel-exact OLED layout and ASCII limits (`sender` 1..15 ASCII, `msg` <=38 ASCII, `source` <=11 ASCII, max 6 tasks with `title` <=23 / `category` <=7, max 10 timetable events with `title` <=21), `deskbot/device/state` (`fw`, `bat`, `batCalibrated` showing `--` when uncalibrated, `rssi`, `dnd`, `buzzer`, `ota`, `ip`), water/action ACKs (`deskbot/device/water_ack`, `deskbot/touch/water_ack`, `deskbot/action`), and `deskbot/device/cmd` (`contrast_high`, `contrast_low`, `ota`).
- **Android Privacy & Bridge Rules:** WhatsApp (`com.whatsapp`) and WhatsApp Business (`com.whatsapp.w4b`) only; explicit consent gate; 90s freshness; `<=3s` burst dedup; `65s` repeat cooldown; ongoing/boilerplate/group-summary filters; `~60s` `{"listener":true}` heartbeat; zero raw WhatsApp message bodies stored in Room.

---

## 2. Current Screen, Service & Component Inventory

### 2.1 Active Navigation & Screens (`MainAppContainer`)
- **OnboardingFlowScreen (3 Steps):** Step 1 Device Link (`deskbot/device/state` + Retry / Continue without robot); Step 2 Notification Consent disclosure + `Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS`; Step 3 Allowlist (`ONLY MY CHATS` vs `ALL CHATS`, WhatsApp / WA Business toggles, mini `OledPreviewCard`).
- **HOME (`HomeScreen`):** Posture & focus hero card (`0..100` or `--`), 10-dot indicator, refresh, `OledPreviewCard` (`STATUS` mode, `--` when `!batCalibrated`), `EYE / CARE` & `HYDRATION` tiles, `NEXT UP` (next enabled `DeskTimetableEvent` + top pending `DeskTask`), `TOP 3 APPS // TODAY` (`TRY BREATHING`, daily limit editor, `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`), and `WHATSAPP BRIDGE` + transport pill (`AWS 8883` / `RECONNECTING` / `OFFLINE` + `ms`).
- **BRIDGE (`BridgeScreen`):** Pixel-exact 128x64 `OledPreviewCard` (`NOTIF` mode: `SAMPLE`, `EDITING`, `HIDDEN_TEXT`), master switch + status chip (`LIVE`, `PAUSED`, `ROBOT OFFLINE`), overflow menu (hide/show text, pause 1h/tomorrow, test alert, clear rules), `ONLY MY CHATS | ALL CHATS` segmented control + confirmation sheet, allowed chats (up to 3 + View all), new chats inbox (`Allow` / `Mute`), `+ Add rule / nickname` (`EXACT` / `CONTAINS` / `STARTS_WITH` / `REGEX`, 1..15 ASCII nickname + live OLED preview), and `OLED TEST SENDER` (1..15 sender, 38 msg).
- **DESK (`DeskScreen`):** `TASKS | TIMETABLE` toggle, sync status chip (`Synced` / `Offline · Will sync`), `6/6 on DeskBot` badge, `CLEAR` action, `OledPreviewCard` (`TASKS` / `TIMETABLE`), task list (max 6, `title/23` + `category/7`), and timetable list (max 10, day/time picker, `title/21`).
- **REPORT (`ReportScreen`):** `TODAY | 7 DAYS` toggle, focus average, posture breakdown (`Good` / `Slouch` / `Phone` / `Drowsy`), hydration streak, 7-day dot-bar history, `APP BUDGET BREAKS`, `TRANSPORT` latency card, and `EXPORT SUMMARY` (`Intent.ACTION_SEND`, `text/plain`).
- **SettingsBottomSheet & PrivacyPolicyDialog:** `20-20-20 EYE BREAK` (`10–60m`), `HYDRATION REMINDER` (`15–120m`), `HARDWARE BUZZER`, `DO NOT DISTURB (DND)`, `HIGH OLED CONTRAST`, `OLED PIXEL GRID OVERLAY`, `DEVICE DIAGNOSTICS & OTA` (`OledPreviewCard` `OTA` mode + `TRIGGER OTA UPDATE WINDOW (10 MIN)`), `Redo setup`, and `Privacy Policy`.

### 2.2 Background Services, Workers & Legacy Unwired Composables
- **Background Services & Workers:** `DeskBotMqttService` (`connectedDevice`, persistent `"DeskBot Active"` notification ID `2001`), `DeskBotNotificationListener` (`BIND_NOTIFICATION_LISTENER_SERVICE`), `BreathingOverlayService` (`dataSync`, `TYPE_APPLICATION_OVERLAY` with `4-4-4-4 BOX` / `4-4-6 CALM`, `DONE BREATHING`, `SNOOZE 2M`, `DISMISS`), `DeskBotReminderReceiver` (`BOOT_COMPLETED`, `WATER_BREAK`, `com.deskbot.os.WATER_REMINDER`, `com.deskbot.os.ACTION_ACKNOWLEDGE_WATER`), and WorkManager workers (`AppBudgetTrackingWorker`, `DailySummaryWorker`, `DataRetentionWorker`, `PurgeDiscoveredWorker`).
- **Unwired Legacy Composables:** Older non-Dot-Matrix composables remain in `MainActivity.kt` and `ui/` (`DashboardScreen`, `AnalyticsScreen`, `DeviceHubScreen`, `UnifiedConfigScreen`, `WhatsAppAllowlistModal`, `DailySummaryReportScreen`, `DeskTimetableManagerCard`, `PostureTrendsChart`, `WhatsAppNicknameManagerModal`).

---

## 3. Captured Screenshots & Visual Evidence
### 01 — HOME Tab

- **Status:** Captured (`audit_screenshots/01_home.png`, 396.9 KB)
- **What It Shows:** Posture & focus hero card, 10-dot indicator, OLED status preview, eye/hydration tiles, NEXT UP, TOP 3 APPS // TODAY, WhatsApp bridge row, and transport/latency pill.

![01 — HOME Tab](audit_screenshots/01_home.png)

### 02 — BRIDGE Tab

- **Status:** Captured (`audit_screenshots/02_bridge.png`, 428.4 KB)
- **What It Shows:** 128x64 OLED notification preview, master switch, ONLY MY CHATS / ALL CHATS allowlist controls, allowed/new chat sections, rule/nickname creator, and OLED test sender.

![02 — BRIDGE Tab](audit_screenshots/02_bridge.png)

### 03 — DESK Tab

- **Status:** Captured (`audit_screenshots/03_desk.png`, 328.3 KB)
- **What It Shows:** TASKS | TIMETABLE segmented view, sync status chip, 6/6 task cap and 10-event timetable cap, and embedded OLED preview.

![03 — DESK Tab](audit_screenshots/03_desk.png)

### 04 — REPORT Tab

- **Status:** Captured (`audit_screenshots/04_report.png`, 376.6 KB)
- **What It Shows:** TODAY | 7 DAYS focus average, posture breakdown, hydration streak, 7-day dot-bar history, app budget breaks, transport latency card, and summary export.

![04 — REPORT Tab](audit_screenshots/04_report.png)

### 05 — Settings Bottom Sheet

- **Status:** Captured (`audit_screenshots/05_settings_sheet.png`, 317.2 KB)
- **What It Shows:** 20-20-20 eye break and hydration sliders, buzzer/DND/contrast/grid toggles, DEVICE DIAGNOSTICS & OTA card with OLED preview, Redo setup, and Privacy Policy.

![05 — Settings Bottom Sheet](audit_screenshots/05_settings_sheet.png)

### 06 — Breathing Overlay

- **Status:** Captured (`audit_screenshots/06_breathing_overlay.png`, 395.6 KB)
- **What It Shows:** Mindful breathing overlay (4-4-4-4 BOX / 4-4-6 CALM, DONE BREATHING, SNOOZE 2M, DISMISS) over active screen.

![06 — Breathing Overlay](audit_screenshots/06_breathing_overlay.png)

---

## 4. Storage, Contracts & Roadmap Gaps

- **Local Persistence:** Room v9 (`deskbot_database`, 9 entities, `fallbackToDestructiveMigration()`, zero WhatsApp message text stored); DataStore (`deskbot_consent_prefs`, `deskbot_user_settings`); SharedPreferences (`deskbot_tasks`, timetable JSON).
- **Multi-User Profiles (Missing):** Single hardcoded Cognito pool (`us-east-1:48245b37-8f77-4002-b31d-a2c09e59ca08`) and single-user Room/task tables; `session_logs.user` (`"Om Kasvala"` in `deskbot_hud.py`) is not modeled or switchable in Android.
- **Extended Historical Analytics (Partial & Buggy Seed):** `ReportScreen` currently supports `TODAY | 7 DAYS` while `DataRetentionWorker` prunes older logs (`14` days) and `SampleDataSeeder.seedOneMonthHistory(..., force = true)` runs on every `MainActivity.onCreate()`, risking overwriting real user history.
- **Remote AI Delay Controls (Missing):** No Android UI or MQTT topic yet reads/updates `01_AI_Engine/deskbot_config.json` `ai_delays` (`slouch_delay`, `drowsy_delay`, `phone_delay`) or `network` thresholds.
- **LAN UDP Port 4210 (AI Engine -> ESP8266 Only):** Currently not used by `03_Android_App` (cloud-first via AWS IoT MQTT).


![alt text](Screenshot_20261209-110421.png) ![alt text](Screenshot_20261209-110724.png) ![alt text](Screenshot_20261209-110424.png) ![alt text](Screenshot_20261209-110447.png) ![alt text](Screenshot_20261209-110712.png) ![alt text](Screenshot_20261209-105614.png) ![alt text](Screenshot_20261209-110721.png) ![alt text](Screenshot_20261209-110714.png) ![alt text](Screenshot_20261209-110430.png) ![alt text](Screenshot_20261209-110708.png) ![alt text](Screenshot_20261209-110444.png) ![alt text](Screenshot_20261209-110703.png)