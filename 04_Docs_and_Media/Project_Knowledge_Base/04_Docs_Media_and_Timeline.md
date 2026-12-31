# 04 — Docs, Media, Git Timeline & Repo Tree Map

---

## 1. Existing Docs & Media Inventory (`04_Docs_and_Media/`)

- **CAD / 3D Printing (`CAD_3D_Printing/`):** `Body1_MainChassis.stl`, `Body2_BackCover.stl`.
- **Presentations (`Presentations/`):** `DeskBot_Review1_Ready_v4.pptx`, `Smart-Mate.pptx`.
- **Reports (`Reports/`):** `DeskBot_why.docx`, `MarathonReport.docx`, `Onsurface.docx`, `ProblemStatement.docx`, `TASK 3 - Project Requirement Documentation.{docx,pdf}`, `TASK 4 - Project Planning with Timeline (HCD).{docx,pdf}`, `TASK 5.{docx,pdf}`, `TASK 6.{docx,pdf}`.
- **Demo Videos (`Demo_Videos/`):** `8` `.mp4` recordings (data collection, slouching, phone detection, live demos).
- **UI Assets & Icons (`UI_Assets_and_Icons/`):** `20` PNG/JPEG assets (dashboard mockups, executive summary graphics, hardware photos).
- **Binaries (`Binaries/`):** `DeskBotV3.zip`, `posture_interference_live_V3.exe` *(binary — not inspected)*.
- **Root Documentation:** `InDetail_Project_Spec.md`, `MASTER_DOC.md`, `Android_App_Current_Audit.md`, `Android_V2_Verification_Report.md`, `Hardware_And_Wireless_OTA_Audit.md`, `03_Android_App/UI_UX_PERF_AUDIT.md`, `03_Android_App/redesign_input/DESKBOT_APP_SNAPSHOT.md`, `03_Android_App/redesign_input/VERIFY_ANSWERS.md`.

---

## 2. Recent Git Commit Timeline (`git log -n 25 --oneline`)

- `00999e3` — `chore(deskbot): untrack KiCad lock files and .history gitlink`
- `92b94b9` — `chore(deskbot): save KiCad footprints, redesign snapshot, and gitignore updates`
- `ea76169` — `perf(android): cache OLED bitmap, static DotLed, and apply Stage 2.5 UX polish`
- `a8722ae` — `test(contract): add cross-node contract verification across desktop, Android, and firmware`
- `f63dda7` — `feat(android): harden listener, multilingual Indic OLED pipeline, 255B limit, debug seed guard, and offline queue expiry`
- `c35d5ef` — `feat(ai-engine): demand gating, camera recovery, bounded queues, DB health, LAN/AWS dots, and soak/benchmark tools`
- `50294a7` — `chore(ai-engine): point PyInstaller spec to deskbot_hud.py and archive legacy bridge/cert`
- `14a1537` — `chore(ai-engine): optimize deskbot_hud v3.9, add WAL async DB, auto camera recovery, and 19 unittest checks`
- `f178248` — `Fix MQTT batteryPct reporting and align bridge slouch_ratio threshold`
- `65f413f` — `Update DeskBot v4.6 sw battery OTA, bridge certs, and HUD slouch ratio`
- `5e9876e` — `feat(ota): add signed HTTPS firmware OTA, HUD v3.9 state, and Android SYSTEM update hub`
- `c079dc5` — `feat(android): tone down dot-matrix UI and add Dark/Light ThemeMode toggle`
- `a4a4c50` — `fix: enforce hardware-only hydration, LazyColumn DESK scroll & breathing ring clearance`
- `16b8d25` — `feat: DeskBot OS v2.0 Room v10 migration, remote AI delay sync, Dot-Matrix UI & device verification`
- `66cad87`–`eb3403c` — HUD v3.8 `BALANCED`/`ECO_BG` mode, exe packaging & benchmarks
- `45c8c96` — Suppress 1-minute WhatsApp repeat/status alerts & document 2000 mAh LiPo calibration
- `f68090b` — Play-safe Tactile Dot Matrix guided breathing pause
- `6d26d73` — Restore Top-3 Apps Used in Tactile Dot Matrix UI
- `d9e6c87`–`aec686d` — Android v4.5 contract sync, transport latency telemetry, OLED preview & battery gating

---

## 3. Repository Tree Map

```text
DeskBot/
├── 01_AI_Engine/                    # Python PC vision engine (deskbot_hud.py v3.9.0)
│   ├── certs/                       # AWS IoT TLS credentials [REDACTED]
│   ├── models/                      # pose_landmarker_lite.task, posture_model_v2/v3.pkl
│   ├── training_pipeline/           # data_collector.py, train_model.py, CSV datasets
│   ├── tests/                       # 30 unittest checks (unit, stress, cross-node)
│   ├── tools/                       # soak_test.py, benchmark_v2_vs_v3.py
│   └── legacy_versions/             # Archived V2/V3 HUD & posture_aws_bridge.py
├── 02_Hardware_Firmware/
│   └── DeskBot_Final/
│       ├── DeskBot_Final.ino        # Frozen ESP8266 v4.6 firmware
│       ├── secrets.h                # Wi-Fi/OTA secrets [REDACTED]
│       ├── ota_push.ps1             # OTA helper script
│       ├── build_ota/               # Compiled OTA firmware binaries
│       └── PCB_KiCad/DeskBot_PCB/   # KiCad schematic (29 parts) & empty PCB (79 B)
├── 03_Android_App/                  # Kotlin/Compose/Room v10 app (v1.0.1)
│   ├── app/src/main/java/com/deskbot/os/
│   │   ├── data/                    # Room v10, DataStore, DAOs, entities
│   │   ├── service/                 # NotificationListener, MQTT, BreathingOverlay, Reminders
│   │   ├── ui/                      # DotMatrixTheme, OledPreviewCard, 4 tabs & sheets
│   │   ├── util/                    # AsciiSanitizer (Indic fallback), SampleDataSeeder
│   │   └── work/                    # Periodic WorkManager tasks
│   ├── app/src/test/                # FirmwareContractSyncTest.kt
│   ├── audit_screenshots/           # Pass A/B audit PNGs
│   ├── redesign_input/              # DESKBOT_APP_SNAPSHOT.md, VERIFY_ANSWERS.md, 22 PNGs
│   └── UI_UX_PERF_AUDIT.md          # Nothing Phone (1) 120 Hz gfxinfo audit
├── 04_Docs_and_Media/
│   ├── CAD_3D_Printing/             # Main chassis & back cover STLs
│   ├── Demo_Videos/                 # 8 demo/test recordings
│   ├── Presentations/               # Review 1 & Smart-Mate decks
│   ├── Reports/                     # Task 3–6 docs & PDFs
│   ├── UI_Assets_and_Icons/         # Graphics & dashboard images
│   └── Project_Knowledge_Base/      # THIS documentation suite
└── (root *.md / *.py)               # Master specs, audits & utility scripts
```
