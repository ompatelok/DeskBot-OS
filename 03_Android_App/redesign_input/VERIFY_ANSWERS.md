# DeskBot OS v4.6 — Verification Answers (Read-Only Source Audit)

All answers below are verified directly against `02_Hardware_Firmware/DeskBot_Final/DeskBot_Final.ino` (v4.6), `01_AI_Engine/deskbot_hud.py`, and `03_Android_App`. **Zero code modified.**

---

## 1. Firmware v4.6 `deskbot/device/state` JSON Payload, Truncation & DND Behavior

**Exact `deskbot/device/state` JSON keys** (`DeskBot_Final.ino:713–729`, `char buf[352]`):
```json
{
  "v": 1,
  "online": true,
  "fw": "<FW_VERSION>",
  "bat": -1,
  "batCalibrated": false,
  "usb": true,
  "dnd": false,
  "buzzer": true,
  "rssi": -55,
  "feed": true,
  "heap": 32000,
  "reset": "<ESP.getResetReason()>",
  "ota": "idle",
  "upd": { "s": "idle", "pct": 0 },
  "ip": "<deviceIP>"
}
```
- `bat`: integer (`-1` when uncalibrated/rail-pegged).
- `batCalibrated`: `BATTERY_ADC_CALIBRATED` (`false` at `DeskBot_Final.ino:57`).
- `usb`: `isUsbPowerPresent()` (returns `!BATTERY_ADC_CALIBRATED || !BATTERY_ADC_ENABLED` at `L317` until PCB `VBUS_SENSE` is wired).
- `ota`: `"active"` when `otaBegun && !due(now, otaUntil)`, else `"idle"`.
- `upd.s`: `"idle" | "window_open" | "downloading" | "rebooting" | "error"`; `upd.pct`: `0..100`.

**Exact OLED Text Truncation Lengths** (buffer sizes include null terminator):
- Notification `src`: `char src[12]` → max **11 ASCII chars** (`AsciiSanitizer.sanitize(source, 11, "WhatsApp")`).
- Notification `sender`: `char sender[16]` → max **15 ASCII chars**.
- Notification `msg`: `char msg[40]` → max **38 ASCII chars** on Android (`AsciiSanitizer.sanitizeMessage`).
- Task `title`: `char title[24]` → max **23 ASCII chars**; `cat`: `char cat[8]` → max **7 ASCII chars**.
- Timetable `title`: `char title[22]` → max **21 ASCII chars**.

**What DND (`isDND`) actually suppresses:**
- `soundAllowed()` (`DeskBot_Final.ino:441`) returns `buzzerEnabled && !isDND` — suppresses **all buzzer audio**.
- Visually, the OLED is **still active** (`drawHeader` shows `"MODE: DND"`, alerts/status continue rendering; it does **not** blank the screen).

---

## 2. Heartbeat Intervals, Freshness Timeouts & MQTT `retain` Flag

- **Firmware `deskbot/device/state` broadcast:** `STATE_PUBLISH_MS = 300000UL` (**5 minutes**, rate-limited to max 1 per `2000UL` / 2s on non-forced publishes at `L708`).
- **Android Notification Listener heartbeat:** `HEARTBEAT_INTERVAL_MS = 60_000L` (**60 s**), payload `{"listener":true}` on `deskbot/notifications/stream` (QoS 0, never queued).
- **Desktop Cloud posture heartbeat:** `cloud_heartbeat_sec = 30.0` s (`deskbot_config.json`), LAN UDP `4210`: `2.0s` (`BALANCED`) / `3.5s` (`ECO_BG`).
- **App-side freshness / timeout windows:**
  - `PACKET_TIMEOUT_WINDOW_MS = 15000L` (**15 s**, `MqttManager.kt:257`) with watchdog interval `2000L` (**2 s**) and `3` consecutive cycles required for state transition.
  - Notification freshness: `MAX_NOTIF_AGE_S = 90L` (**90 s**, both Android `FirmwareContract` and FW `NOTIF_MAX_AGE_S = 90`).
  - Listener burst dedup: **3 s** (`3000L`); repeat cooldown: **65 s** (`65_000L`).
  - Offline queue expiry (`shouldDropExpiredOfflineItem`): `deskbot/notifications/stream` **90 s**, `deskbot/device/cmd` & `deskbot/ota/trigger` **120 s**, idempotent state syncs **24 h**.
- **MQTT `retain` flag:**
  - **Android `AWSIotMqttManager.publishString(...)`:** Does **not** set `retain` (always `retain = false`).
  - **Firmware `PubSubClient.publish(topic, buf)`:** Calls the 2-arg overload (`retain = false`).
  - **Desktop `deskbot_hud.py`:** Publishes **retained QoS 1** on `deskbot/ai/delays/state` and `deskbot/hud/state` via `_publish_retained_qos1()` (`paho.publish(..., qos=1, retain=True)`). Live posture & notification streams are **never** retained.

---

## 3. Acknowledgments & Reading Current PC Delay Values

- **Task / Timetable `rev` ACK from ESP8266:** **No.** `handleTasks` (`L878–L893`) and `handleTimetable` (`L895–L912`) ignore `rev` and do **not** publish any ACK back to Android.
- **`deskbot/ai/delays/set` ACK from PC:** **Yes.** `deskbot_hud.py` validates `device` + integer range `1..300`, saves atomically, and publishes:
  - `deskbot/ai/delays/ack` (QoS 1): `{"device":"...","requestId":"...","status":"applied","schemaVersion":1,"ai_delays":{...}}`
  - `deskbot/ai/delays/state` (QoS 1, **retained**): current confirmed `ai_delays` snapshot.
- **Can Android read current PC delay values?** **Yes.** `MqttManager.kt:581–582` subscribes to both `deskbot/ai/delays/ack` and retained `deskbot/ai/delays/state`, updating `_aiDelaysState` (`StateFlow<AiDelaysSnapshot>`).

---

## 4. Language Modes, Reminder Step Increments & Trends Threshold

- **OLED Script Modes (`OledScriptMode`, `AsciiSanitizer.kt`):**
  1. `AUTO_TRANSLITERATE` (`AUTO`, default): emoji-to-ASCII tag map (`👍`→`[OK]`, `❤️`→`<3`, `📞`→`[CALL]`, `📷`→`[IMG]`, `🔥`→`[HOT]`, `😂`→`XD`, `😊`/`😀`/`🙂`→`:)`) → Android ICU `Transliterator` (`"Any-Latin; Latin-ASCII"`, fallback `"Any-Latin"`) → pure-Kotlin Gujarati/Devanagari fallback (`transliterateIndicFallback`) → strict ASCII `32..126` → if still blank on non-Latin script, `[<Lang> Msg]` (e.g., `[Gujarati Msg]`, `[Regional Msg]`).
  2. `SENDER_TAG_ONLY` (`TAG ONLY`): transliterates sender; replaces non-Latin message body with `[<Lang> Msg]`.
  3. `STRICT_ASCII` (`ASCII`): keeps ASCII verbatim (after emoji tags); replaces non-ASCII-only body with `[Non-ASCII Msg]`.
- **Eye-break & Water reminder sliders (`OnboardingAndSettings.kt:619–652`):**
  - **20-20-20 Eye Break:** range `10..60 min`, `steps = 9` → **`5 min` increments** (`10, 15, 20, ..., 60`).
  - **Hydration Reminder:** range `15..120 min`, `steps = 6` → **`15 min` increments** (`15, 30, 45, 60, 75, 90, 105, 120`), plus preset chips **`30m`, `45m`, `60m`**.
- **Trends minimum-data threshold (`ReportScreen.kt`):**
  - **TODAY / 7D:** renders immediately from any `>= 1` sample/summary (shows empty text when `0`).
  - **30D Heatstrip:** shows `"Collecting data · X of 30 days"` whenever `recent30.size < 30` (`ReportScreen.kt:284`).

---

## 5. Verbatim Notification Listener Consent Disclosure & Nothing OS Menu Path

**Exact word-for-word text** (`OnboardingAndSettings.kt:142–157`):
- Heading: `Notification consent`
- Line 1: `1. Strictly WhatsApp: DeskBot only inspects WhatsApp and WA Business notifications.`
- Line 2: `2. Ephemeral & Live: Messages are sanitized to 15/38 ASCII chars, shown for 5s on OLED, and never stored remotely.`
- Line 3: `3. Zero Contact Permissions: Your address book is never accessed; you control who appears.`
- Button: `AGREE & OPEN SETTINGS`

**Android 15 / Nothing OS menu path for "Allow restricted settings" (sideloaded APKs):**
`Settings → Apps → See all apps → DeskBot OS → ⋮ (top-right overflow menu) → Allow restricted settings`, then return to `Settings → Apps → Special app access → Notification access → DeskBot OS → Allow`.

---

## 6. Hardware Touch Sensor for Water Logging

- **Yes, actively wired and implemented.** `DeskBot_Final.ino:50` defines `#define TOUCH_PIN 14 // D5` (`TTP223` capacitive touch sensor, configured `pinMode(TOUCH_PIN, INPUT)` at `L1895`, polled at `L1253`).
- Tapping the touch sensor during a water reminder triggers `queueEvent(EV_WATER_ACK)` (`L1315`), plays `SND_WATER_OK`, and publishes to `deskbot/device/water_ack` (`{"ack":true,"event":"WATER_DRANK","source":"capacitive_touch","timestamp":...,"ts":...}`).
- Current Android copy (`HW SYNC` / read-only `HYDRATION` tile) is **accurate** and should be kept.

---

## 7. Screenshot Location for Design Review

All **22 verified PNG screenshots** referenced by [DESKBOT_APP_SNAPSHOT.md](file:///D:/Marwadi%20University%20(D)/DeskBot/03_Android_App/redesign_input/DESKBOT_APP_SNAPSHOT.md) are saved in:

`D:\Marwadi University (D)\DeskBot\03_Android_App\redesign_input\screenshots\`

Files (`22` PNGs):
`00a_onboarding_step1.png`, `00b_onboarding_step2.png`, `00c_onboarding_step3.png`, `01_home.png`, `01b_home_scrolled.png`, `01c_profile_sheet.png`, `02_bridge_top.png`, `02b_bridge_health.png`, `03_desk_tasks.png`, `03b_desk_timetable.png`, `03c_desk_add_task_sheet.png`, `04_report_today.png`, `04b_report_7d.png`, `04c_report_30d.png`, `05_settings_dark.png`, `05b_settings_language_oled.png`, `05c_settings_reminders_ota.png`, `06_light_home.png`, `06b_light_settings.png`, `06c_light_bridge.png`, `06d_light_desk.png`, `06e_light_report.png`.
