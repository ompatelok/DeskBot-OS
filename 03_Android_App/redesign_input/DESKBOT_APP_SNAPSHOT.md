   # DeskBot OS Android — Complete Redesign Snapshot

**Package:** `com.deskbot.os` (`v1.0.1`, `versionCode=10001`, `minSdk=26`, `targetSdk=36`)  
**Stack:** Kotlin + Jetpack Compose + Material 3 + Room v10 + DataStore + Coroutines + AWS IoT Core MQTT/TLS (`8883`)  
**Target Device:** Nothing Phone (1) (`A063`, Android 15 / API 35, `1080×2400` @ `420 dpi`, `120 Hz` / `8.33 ms` frame budget)

---

## 1. Project & Hardware Context

DeskBot OS is the Android companion app for a physical desktop wellness & notification robot powered by an **ESP8266 (ESP-12F)** microcontroller:
- **Display:** 1.3" **SH1106 128×64 monochrome I2C OLED** (`GPIO4` SDA / `GPIO5` SCL) — renders live focus score, posture expressions, WhatsApp alerts, up to 6 tasks, up to 10 timetable slots, and OTA progress.
- **Sensors / Actuators:** TTP223 capacitive touch sensor (`GPIO14`) for hardware-only water/alert acknowledgment; passive piezo buzzer (`GPIO12`).
- **Power:** 2000 mAh 1S LiPo pack (`A0` ADC currently uncalibrated → `batCalibrated: false` → must display `--`).
- **Companion PC Vision Engine (`01_AI_Engine/deskbot_hud.py`):** Sends live posture/focus telemetry over LAN UDP `4210` (PC→ESP8266 only) and AWS IoT Core (`deskbot/posture/live`), and receives remote AI delay updates (`deskbot/ai/delays/set`).

**Core User Flows:**
1. Monitor live posture, focus score, hydration streak (hardware-only), eye-care cadence, and Top 3 distracting apps.
2. Bridge WhatsApp / WA Business notifications live to the 128×64 OLED (zero message storage, strict ASCII/Indic transliteration, allowlist or all-chats mode, nicknames, mute rules, quiet hours).
3. Manage up to 6 desk tasks & 10 timetable slots synced to the robot.
4. Review Today / 7-day / 30-day wellness trends and export a plain-text report.
5. Switch operator profiles, configure AI delays, reminder intervals, theme (Dark/Light), language/OLED script mode, and OTA updates.

---

## 2. Current Feature & Navigation Map

**Top Bar (`56dp`):** Operator Profile pill (`[●OM ▾]`) + `DESKBOT` dot-matrix wordmark + device status LED (long-press for FW/latency) + Settings gear (`⚙`).  
**Bottom Bar (`64dp`, 4 destinations):** `HOME` · `BRIDGE` · `DESK` · `REPORT`

| Screen / Modal | File | Actions & Controls |
| --- | --- | --- |
| **Main Shell / Nav** | `MainActivity.kt` | Hosts 4-tab scaffold, top bar, `SettingsBottomSheet`, `OperatorProfileSheet`, and onboarding gate. |
| **Onboarding (3-step)** | `OnboardingAndSettings.kt` | Step 1: Device link heartbeat · Step 2: Notification access disclosure · Step 3: `ONLY MY CHATS` vs `ALL CHATS` choice. |
| **HOME Tab** | `HomeScreen.kt`, `OledPreviewCard.kt`, `TopThreeAppsCard.kt` | Posture/focus hero + dot-strip + live OLED status preview; `EYE / CARE` & read-only `HYDRATION` tiles; `NEXT UP` timeline (timetable + top task); `TOP 3 APPS` budgets + `TRY BREATHING`; Bridge status jump row. |
| **BRIDGE Tab** | `BridgeScreen.kt`, `OledPreviewCard.kt` | Live `128×64` NOTIF preview; master switch + overflow menu (`Pause 1h`, `Privacy ledger`, `Clear rules`); WA/WA Business toggles; `ONLY MY CHATS | ALL CHATS` segmented control; `ALLOWED CHATS` (max 3 inline + `VIEW ALL` sheet); `NEW CHATS INBOX` (`ALLOW`/`MUTE` + `REVIEW` sheet); `+ ADD RULE / NICKNAME` sheet (regex tester); **Listener Health** card (4 states + Local Quiet Hours); expandable **Tools · OLED Test Sender**. |
| **DESK Tab** | `DeskScreen.kt`, `OledPreviewCard.kt` | `TASKS | TIMETABLE` underline tabs; sync status chip (`SYNCED · 3/6`); `CLEAR ALL`; sticky `SH1106 · 128x64` preview; task/timetable rows + empty ghost slots; floating `+` FAB (`FULL` when capped) + add/edit bottom sheets. |
| **REPORT Tab** | `ReportScreen.kt`, `PostureTrendsChart.kt` | `TODAY | 7D | 30D` tabs; hero focus score + delta chip; 24-dot posture distribution bar; hydration summary; grouped `APP BUDGET BREAKS`; collapsible `TRANSPORT DIAGNOSTICS`; `EXPORT REPORT` (`ACTION_SEND` text/plain). |
| **Settings Bottom Sheet** | `OnboardingAndSettings.kt` | `APPEARANCE` (`DARK | LIGHT`); `LANGUAGE & OLED` (`AUTO | TAG ONLY | ASCII` + mode hint + 11 language chips + custom language input); `AI DETECTION` (Slouch/Drowsy/Phone delay steppers + `APPLY TO PC`/`RESET`); `REMINDERS` (sliders + buzzer toggle); `DEVICE & OTA`; `SYSTEM` (FW/HUD/Android versions + 4-step OTA stepper). |
| **Operator Profile Sheet** | `OperatorProfileSheet.kt` | Switch active operator (scopes tasks, timetable, logs & WA bridge consent), `+ ADD OPERATOR` (1–24 chars), rename alias, safe delete (`KEEP LOGS` vs `DELETE LOGS`). |
| **Breathing Overlay Service** | `BreathingOverlayService.kt` | Play-safe guided breathing pause (`4-4-4-4 BOX` / `4-4-6 CALM`) triggered on app budget violation or manual `TRY BREATHING`. |

---

## 3. Current Design System (`DotMatrixTheme.kt`)

### Color Tokens
| Token | Dark Mode | Light Mode |
| --- | --- | --- |
| `bg` | `#0A0D11` | `#F4F6F9` |
| `card` | `#10151B` | `#FFFFFF` |
| `raised` | `#151C24` | `#EBEFF5` |
| `hairline` / `hairlineStrong` | `#1E2630` / `#2B3644` | `#DCE2EA` / `#C2CBD6` |
| `textPrimary` | `#EDEFF2` | `#111827` |
| `textSecondary` / `textInactive` | `#9AA6B2` / `#8793A0` | `#4B5563` / `#6B7280` |
| `accent` / `accentTint` / `onAccent` | `#00F0FF` / `#0A3B40` / `#001417` | `#007A8C` / `#E0F4F7` / `#FFFFFF` |
| `ok` / `warn` / `bad` | `#A3E635` / `#FBBF24` / `#FF6B6B` | `#2E7D32` / `#B45309` / `#C62828` |
| `offlineTint` | `#5B6270` | `#6B7280` |
| Hardware OLED (always dark) | Bezel `#12151A`, Screen `#0A0D11`, Border `#2B3644`, Lit `#EAF6FF` | Same |

### Typography & Spacing
- **Hero / Telemetry:** `FontFamily.Monospace` (`tnum`), `44sp` Bold (`TelemetryHero`), `22sp` Bold (`TelemetryValue`).
- **UI / Body:** `FontFamily.SansSerif`, `16sp` SemiBold (`BodySansTitle`), `14sp` Normal/SemiBold (`BodySans`/`RowTitle`), `12sp` (`SectionTitle`/`RowMeta`), `11sp` (`ChipLabel`).
- **Spacing & Radii:** `16dp` screen margin, `16dp` card padding, `12dp` card gap, `24dp` section gap, `56dp` list row min height, `32dp` chip height, `52dp` primary button, `14dp` card radius, `28dp` sheet top radius, `6dp` OLED bezel radius, `shadowElevation = 0dp`.

### Known UI/UX Pain Points & Performance Notes
- **Fixed in Pass A/B (`OledPreviewCard` cached `4×` `ImageBitmap` + static `DotLed`):** `DESK` dropped `18ms → 8ms` median (`0` slow draw), `HOME` dropped `17ms → 9ms` median (`33 → 2` slow draw).
- **Still open for redesign:**
  - `MainActivity.kt` holds **23 root-level `collectAsState()` calls** (telemetry ticks recompose too broadly).
  - `HomeScreen`, `BridgeScreen`, `ReportScreen`, and `SettingsBottomSheet` still use eager `Column(Modifier.verticalScroll())` instead of `LazyColumn` (`BRIDGE` still shows UI-thread jank when all 66 discovered chats + rules are present).
  - Many clickable chips/icon buttons are visually `32dp` — redesign should ensure `>= 48dp` touch targets.
  - Bottom-heavy density on `BRIDGE` (many nested cards & sub-sheets); can be simplified into cleaner progressive disclosure.

---

## 4. Screen-by-Screen Visual Inventory

| Screenshot | Screen / State | Works Well | Feels Weak / Opportunity |
| --- | --- | --- | --- |
| ![Onboarding Step 1](screenshots/00a_onboarding_step1.png) | **Onboarding Step 1 (Device Link)** | Clean 3-step setup progress, clear live heartbeat detection. | Displays hardcoded **`FW 4.5`** string even when hardware is v4.6. |
| ![Onboarding Step 2](screenshots/00b_onboarding_step2.png) | **Onboarding Step 2 (Notification Consent)** | Honest 3-point Play Store privacy disclosure + clear status pill. | Visually text-heavy; could use tighter iconography. |
| ![Onboarding Step 3](screenshots/00c_onboarding_step3.png) | **Onboarding Step 3 (Allowlist Choice)** | Clear side-by-side choice (`ONLY MY CHATS` recommended vs `ALL CHATS`). | Could preview how each choice affects the OLED screen. |
| ![HOME Top](screenshots/01_home.png) | **HOME (Top, Dark)** | Crisp `100%` dot hero, clear `EYE / CARE` & `HYDRATION` (`GOAL MET`), clean `NEXT UP` timeline. | Dense card stack; `OledPreviewCard` takes large vertical space above the fold. |
| ![HOME Scrolled](screenshots/01b_home_scrolled.png) | **HOME (Scrolled, Dark)** | Shows `TOP 3 APPS` budgets + `TRY BREATHING` CTA and Bridge status row. | Eager scroll column; could group secondary cards more compactly. |
| ![Profile Sheet](screenshots/01c_profile_sheet.png) | **Operator Profile Sheet** | Clean half-height switcher with `ACTIVE` chip, `+ ADD OPERATOR`, and safe delete. | Minimal visual differentiation between operators besides initials. |
| ![BRIDGE Top](screenshots/02_bridge_top.png) | **BRIDGE (Top, Dark)** | Sharp `SH1106 · 128x64` NOTIF preview, clear `ONLY MY CHATS | ALL CHATS` switch. | Busy control cluster; WhatsApp/WA Business chips + overflow + master switch compete visually. |
| ![BRIDGE Health](screenshots/02b_bridge_health.png) | **BRIDGE (Health & Quiet Hours)** | Honest 4-state **Listener Health** (`ENABLED`, `CONNECTED`, `NONE YET`, `MAY STOP · FIX`) + Quiet Hours. | Battery warning row (`MAY STOP · FIX`) is text-only — could be a direct actionable tap target. |
| ![DESK Tasks](screenshots/03_desk_tasks.png) | **DESK (Tasks, Dark)** | Clear `TASKS | TIMETABLE` underline tabs, `SYNCED · 3/6`, ghost slots, floating `+` FAB. | Sticky OLED preview leaves limited vertical room for >3 tasks. |
| ![DESK Timetable](screenshots/03b_desk_timetable.png) | **DESK (Timetable, Dark)** | Shows up to 10 weekday/daily slots with live `ON DESKBOT` badges and switches. | Sticky preview + row density can feel tight on smaller phones. |
| ![DESK Add Task](screenshots/03c_desk_add_task_sheet.png) | **DESK (Add Task Sheet)** | Focused bottom sheet for creating a task synced to the robot. | Minimal visual preview of OLED truncation length. |
| ![REPORT Today](screenshots/04_report_today.png) | **REPORT (Today, Dark)** | Fastest screen (`8ms` median), clean 24-dot posture bar, grouped `APP BUDGET BREAKS`, `1 day` fix. | Could benefit from richer visual hierarchy/cards for 7D and 30D trends. |
| ![REPORT 7D](screenshots/04b_report_7d.png) | **REPORT (7D, Dark)** | Compact 7-day trend summary. | Could show clearer day-over-day labels and empty-state guidance. |
| ![REPORT 30D](screenshots/04c_report_30d.png) | **REPORT (30D, Dark)** | 5×6 dot-matrix consistency heatstrip + `Collecting data` state. | Cell tap tooltip feels subtle. |
| ![SETTINGS Dark](screenshots/05_settings_dark.png) | **Settings Sheet (Dark)** | Clean collapsible sections (`AI DETECTION`, `REMINDERS`, `DEVICE & OTA`, `SYSTEM`). | Full-height sheet holds many unrelated controls; grouping could feel calmer. |
| ![SETTINGS Language](screenshots/05b_settings_language_oled.png) | **LANGUAGE & OLED Expanded** | Clear `AUTO | TAG ONLY | ASCII` + mode hint + preset chips + custom language input. | Preset chip row requires horizontal scrolling; searchable picker or grid would be nicer. |
| ![SETTINGS Reminders/OTA](screenshots/05c_settings_reminders_ota.png) | **Settings Reminders / Device & OTA / System** | Exposes hydration/eye sliders, buzzer, power gate, and 4-step OTA stepper. | Long vertical scroll inside a modal sheet. |
| ![LIGHT Home](screenshots/06_light_home.png) | **HOME (Light Mode)** | Strong contrast; dark OLED bezel pops sharply against light cards. | Subtle visual jump between stark black bezel and airy white canvas. |
| ![LIGHT Settings](screenshots/06b_light_settings.png) | **Settings Sheet (Light Mode)** | Clean borders and legible cyan accents. | Same dense grouping as Dark mode. |
| ![LIGHT Bridge](screenshots/06c_light_bridge.png) | **BRIDGE (Light Mode + Permission & Empty State)** | Crisp `NOTIFICATION ACCESS REQUIRED` banner + `ALLOWED CHATS (0)` empty state. | `Alex Rivera ?` shows literal `?` for unmapped emoji on fresh install. |
| ![LIGHT Desk](screenshots/06d_light_desk.png) | **DESK (Light Mode)** | Very clean task cards, OLED preview, and empty slots. | Full-width rows could use more compact padding. |
| ![LIGHT Report](screenshots/06e_light_report.png) | **REPORT (Light Mode)** | Super readable `94%` hero, `SAMPLE` chip, and grouped `APP BUDGET BREAKS`. | Slight visual clutter with stacked single-line rows. |

---

## 5. Hard Technical Constraints (Must Preserve in Redesign)

1. **Stack & No Breaking Schema Changes:** Kotlin + Jetpack Compose + Material 3 + Room **v10** (do not drop/change Room schema or `MIGRATION_9_10`). Keep zero `READ_CONTACTS` permission and zero raw message-body storage.
2. **Firmware v4.6 MQTT / Payload Contract (Strictly Frozen):**
   - `deskbot/posture/live` (QoS 0), `deskbot/analytics/sync` (QoS 1), `deskbot/notifications/stream` (QoS 0, `retain=false`, `<= 255 B` UTF-8 JSON, `id`/`source`/`sender` `1..15` ASCII / `msg` `<= 38` ASCII / `ts` / `ageS <= 90`, `{"listener":true}` heartbeat).
   - `deskbot/tasks/sync` (max 6, `title <= 23`, `category <= 7` ASCII, `rev`), `deskbot/timetable/sync` (max 10, `title <= 21` ASCII, `rev`).
   - `deskbot/settings/dnd`, `deskbot/settings/intervals`, `deskbot/device/{state,events,water_ack,cmd}`, `deskbot/ai/delays/{set,ack,state}`, `deskbot/hud/{state,cmd}`, `deskbot/ota/{trigger,status}`.
   - **LAN UDP `4210`** is PC → ESP8266 only (do not add UDP to Android).
3. **Hardware & Privacy Invariants:**
   - **Uncalibrated Battery:** Keep showing `--` whenever `batCalibrated == false`.
   - **Hardware-Only Hydration:** Keep `HYDRATION` tile on `HOME` **read-only** (real counts come only from ESP8266 touch sensor `water_ack`).
   - **Multilingual Pipeline:** Preserve `AsciiSanitizer` (`mapEmojisToAsciiTags` → ICU `Transliterator` → pure-Kotlin Gujarati/Devanagari fallback → `detectNonLatinScriptTag` → `32..126` ASCII → `<= 255 B` JSON) and DataStore-persisted `preferredLanguage` + `oledScriptMode`.
   - **Play-Safe Breathing Overlay:** Never create deceptive lock screens or block emergency/system navigation; keep explicit `DONE`/`DISMISS` controls.
4. **Performance Budget (`120 Hz` / `8.33 ms`):**
   - Keep `OledPreviewCard` rendered via cached `ImageBitmap` (never return to per-pixel `drawRect()` loops).
   - Keep `DotLed` static (no idle `rememberInfiniteTransition` spinning at 120 Hz).
