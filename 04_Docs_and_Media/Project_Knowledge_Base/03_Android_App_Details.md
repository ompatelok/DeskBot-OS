# 03 — Android Companion App Details (`03_Android_App/`)

**Package:** `com.deskbot.os` | **Version:** `1.0.1` (`versionCode=10001`)  
**SDK:** `minSdk=26`, `targetSdk=36` | **Gradle:** `8.7` (offline cache at `D:\DevCaches\.gradle`)  
**Test Device:** Nothing Phone (1) (`A063`, Android 15 / API 35, `1080×2400` @ `120 Hz` / `8.33 ms` budget)

---

## 1. File-by-File Inventory (`app/src/main/java/com/deskbot/os/`)

- **Root:** `MainActivity.kt` (4-tab shell, top bar, sheets, onboarding gate), `MqttManager.kt` (AWS IoT Core TLS singleton, `FirmwareContract` monotonic `rev`, `<=255 B` UTF-8 JSON limit, monotonic offline queue expiry).
- **Data (`data/`):** `DeskBotDatabase.kt` (Room **v10**, explicit `MIGRATION_9_10`), `ConsentManager.kt` (profile-scoped consent, allowlist mode, Quiet Hours, `lastForwardedMs`), `SettingsManager.kt` (eye/water intervals, buzzer, `ThemeMode`, `preferredLanguage`, `OledScriptMode`), `V2EntitiesAndDaos.kt` (`OperatorProfileEntity`, `ProfileAliasEntity`, `AiSessionLogEntity`, `PendingOperationEntity`), `PostureEntity.kt`, `PostureDao.kt`, `PostureRepository.kt`, `PostureDailyRollupEntity.kt`, `DailySummaryEntity.kt`, `FilterEntities.kt`, `FilterDao.kt`, `DeskTimetableEvent.kt`, `AppBlockingRule.kt`, `AppLimitBreakEvent.kt`, `WaterReminderEvent.kt`.
- **Services (`service/`):** `DeskBotNotificationListener.kt` (bounded `Channel(32, DROP_OLDEST)`, single-consumer 3s dedup, 65s repeat cooldown, 90s freshness, ReDoS regex guard, `requestRebind()`, non-blocking `@Volatile` language/mode cache), `DeskBotMqttService.kt` (`connectedDevice` FGS), `BreathingOverlayService.kt` (`dataSync` FGS w/ explicit API-29+ `ServiceInfo`), `DeskBotReminderReceiver.kt`, `StandaloneReminderScheduler.kt`.
- **UI (`ui/`):** `DotMatrixTheme.kt` (Dark/Light tokens + static `DotLed`), `DotMatrixGlyphs.kt`, `OledPreviewCard.kt` (cached `4×` `ImageBitmap` + `FilterQuality.None`), `HomeScreen.kt`, `BridgeScreen.kt`, `DeskScreen.kt`, `ReportScreen.kt`, `OnboardingAndSettings.kt`, `OperatorProfileSheet.kt`, `TopThreeAppsCard.kt`, `PostureTrendsChart.kt`, `AnalyticsViewModel.kt`, `AnalyticsViewModelFactory.kt`.
- **Util (`util/`):** `AsciiSanitizer.kt` (emoji tags → ICU `Transliterator` → pure-Kotlin Gujarati/Devanagari fallback → script tag → `32..126` ASCII), `SampleDataSeeder.kt` (strictly `BuildConfig.DEBUG`-gated).
- **Work (`work/`):** `AppBudgetTrackingWorker.kt`, `DailySummaryWorker.kt`, `DataRetentionWorker.kt`, `PurgeDiscoveredWorker.kt`.
- **Tests (`app/src/test/`):** `FirmwareContractSyncTest.kt`.

---

## 2. Permissions & Play Store Compliance

- **NO `READ_CONTACTS` permission.** Zero raw message-body storage.
- **Manifest permissions:** `INTERNET`, `POST_NOTIFICATIONS`, `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `CHANGE_NETWORK_STATE`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_STATE`, `SCHEDULE_EXACT_ALARM`.
- **Verbatim Consent Disclosure (`OnboardingAndSettings.kt:142–157`):**
  1. `1. Strictly WhatsApp: DeskBot only inspects WhatsApp and WA Business notifications.`
  2. `2. Ephemeral & Live: Messages are sanitized to 15/38 ASCII chars, shown for 5s on OLED, and never stored remotely.`
  3. `3. Zero Contact Permissions: Your address book is never accessed; you control who appears.`
- **Nothing OS sideload note:** `Settings → Apps → See all apps → DeskBot OS → ⋮ → Allow restricted settings`, then enable Notification Access.

---

## 3. Scroll Performance Metrics (`UI_UX_PERF_AUDIT.md`, Pass A + Pass B)

| Screen | Baseline Median / Janky / Slow Draw | Final (Pass B) Median / Janky / Slow Draw | Improvement |
| --- | --- | --- | --- |
| **`DESK`** | `18 ms` / `14.42%` / `31` | **`8 ms` / `3.17%` / `0`** | **`2.25×` faster (120 Hz)** |
| **`HOME`** | `17 ms` / `13.31%` (`100%` legacy) / `33` | **`9 ms` / `29.74%` legacy / `2`** | **`-94%` slow draw** |
| **`REPORT`** | `8 ms` / `1.27%` / `0` | **`8 ms` / `2.80%` / `0`** | Smooth |
| **`SETTINGS`** | `7 ms` / `3.15%` / `0` | **`8 ms` / `3.75%` / `2`** | Smooth |
| **`BRIDGE`** | `9 ms` / `4.93%` / `4` | `17 ms` / `31.79%` / `1` | `Slow Draw -75%`; UI-thread spike from eager `verticalScroll` |

---

## 4. Redesign Snapshot & Spec Status

- **`03_Android_App/redesign_input/DESKBOT_APP_SNAPSHOT.md`:** Complete handoff snapshot (context, nav map, tokens, visual inventory, hard constraints).
- **`03_Android_App/redesign_input/VERIFY_ANSWERS.md`:** 7-point source-verified factual Q&A.
- **`03_Android_App/redesign_input/screenshots/`:** **`22` verified PNGs** (Onboarding 1–3, Home, Profile, Bridge, Desk Tasks/Timetable/Add Sheet, Report Today/7D/30D, Settings Dark/Language/Reminders, Light Mode across all 4 tabs + Settings).
- **`REDESIGN_MASTER.md` / `REDESIGN_STATE.md`:** `NOT FOUND` in repository at audit time.
