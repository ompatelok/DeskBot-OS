# 02 — Hardware & Firmware Details (`02_Hardware_Firmware/`)

---

## 1. File-by-File Inventory

| Path | Purpose |
| --- | --- |
| `02_Hardware_Firmware/DeskBot_Final/DeskBot_Final.ino` | Active ESP8266 firmware (`FW_VERSION = "4.6"`, `1,997` lines). **Frozen through Review 2.** |
| `02_Hardware_Firmware/DeskBot_Final/secrets.h` | Wi-Fi & credential header (**`[REDACTED]`**). |
| `02_Hardware_Firmware/DeskBot_Final/ota_push.ps1` | PowerShell helper for OTA pushing. |
| `02_Hardware_Firmware/DeskBot_Final/build_ota/` | Compiled OTA binaries (`DeskBot_Final.ino.bin`, `.elf`, `.map`). |
| `02_Hardware_Firmware/DeskBot_Final/DeskBot_Final.ino.bak_*` | Pre-edit backup copies (`3` files). |
| `02_Hardware_Firmware/DeskBot_Final/PCB_KiCad/DeskBot_PCB/DeskBot_PCB.kicad_sch` | Complete KiCad schematic (`172,040` bytes, `29` components). |
| `02_Hardware_Firmware/DeskBot_Final/PCB_KiCad/DeskBot_PCB/DeskBot_PCB.kicad_pcb` | PCB layout file (**`79` bytes — empty, 0 footprints, 0 tracks, 0 vias**). |
| `02_Hardware_Firmware/DeskBot_Final/PCB_KiCad/DeskBot_PCB/DeskBot_PCB.kicad_pro` | KiCad project config (`16,882` bytes). |

---

## 2. Firmware v4.6 Architecture (`DeskBot_Final.ino`)

- **Core Libraries:** `ESP8266WiFi`, `ESP8266WiFiMulti`, `ESP8266mDNS`, `WiFiUdp`, `ArduinoOTA`, `ESP8266httpUpdate`, `PubSubClient` (`MQTT_MAX_PACKET_SIZE = 1024`), `ArduinoJson`, `Wire`, `Adafruit_GFX`, `Adafruit_SH110X`, `LittleFS`.
- **OLED Display:** `SH1106` `128×64` I2C (`0x3C`, `OLED_RESET = -1`, `400 kHz`), contrast presets: normal `150`, high `255`, alert `240`, dim `40`, lowbat `50`.
- **Firmware GPIOs:**
  - `BUZZER_PIN = 12` (`D6`), `BUZZER_IDLE_LEVEL = HIGH`
  - `TOUCH_PIN = 14` (`D5`), `TTP223` capacitive touch sensor (polls water ACK → `deskbot/device/water_ack`)
  - `BATTERY_ADC_PIN = A0` (`BATTERY_ADC_CALIBRATED = false` → displays `--`)
- **Buffer / Truncation Limits (null-terminated):**
  - `src[12]` (max **11** ASCII), `sender[16]` (max **15** ASCII), `msg[40]` (max **38** ASCII)
  - Task `title[24]` (max **23** ASCII), `cat[8]` (max **7** ASCII)
  - Timetable `title[22]` (max **21** ASCII)
- **DND Behavior:** `soundAllowed()` returns `buzzerEnabled && !isDND` — suppresses **sound only**; OLED remains active (`MODE: DND`).
- **Heartbeat & Freshness:**
  - `STATE_PUBLISH_MS = 300000UL` (`5` min, rate-limited `>= 2000 ms` on non-forced publishes).
  - `NOTIF_MAX_AGE_S = 90` s (checked only when `timeSynced == true`).
  - `LAN_UDP_PORT = 4210`, `char buf[256]` (reads `<= 255` bytes).
  - `deskbot/device/state` JSON keys: `v`, `online`, `fw`, `bat`, `batCalibrated`, `usb`, `dnd`, `buzzer`, `rssi`, `feed`, `heap`, `reset`, `ota`, `upd: {s, pct}`, `ip`.
- **OTA Flow:**
  - `deskbot/ota/trigger` (HTTPS URL, `requestId`, `ts` freshness `<= 120s`, power gate `isOtaPowerSafe()`, flash check `>= 4 MB` / `>= 320 KB` free).
  - Uses `BearSSL::WiFiClientSecure` with trusted CA (never `setInsecure()`).
  - **Known post-Viva gotcha:** `handleOtaTrigger` does **not** call `client.disconnect()` before opening the second BearSSL HTTPS TLS socket (high heap risk on ~50 KB ESP8266 heap).

---

## 3. KiCad Schematic BOM (`DeskBot_PCB.kicad_sch` — `29` Verified Components)

| Ref | Value | Assigned Footprint | Library Symbol |
| --- | --- | --- | --- |
| `BZ1` | `Buzzer` | `Buzzer_Beeper:Buzzer_12x9.5RM7.6` | `Device:Buzzer` |
| `C1` | `10uF` | `Capacitor_SMD:C_0805_2012Metric` | `Device:C` |
| `C2` | `10uF` | `Capacitor_SMD:C_0805_2012Metric` | `Device:C` |
| `C3` | `10uF` | `Capacitor_SMD:C_0805_2012Metric` | `Device:C` |
| `D1` | `SMAJ5.0A` | `Diode_SMD:D_SMA` | `Diode:SMAJ5.0A` |
| `D2` | `LED` | `LED_SMD:LED_0805_2012Metric` | `Device:LED` |
| `D3` | `LED` | `LED_SMD:LED_0805_2012Metric` | `Device:LED` |
| `D4` | `1N4148` | `Diode_SMD:D_SOD-123` | `Device:D` |
| `F1` | `1.1A` | `Fuse:Fuse_0805_2012Metric` | `Device:Polyfuse` |
| `J1` | `USB_C_Receptacle_PowerOnly_6P` | `Connector_USB:USB_C_Receptacle_GCT_USB4125-xx-x-0190_6P_TopMnt_Horizontal` | `Connector:USB_C_Receptacle_PowerOnly_6P` |
| `J2` | `Conn_01x02_Pin` | `Connector_JST:JST_PH_S2B-PH-SM4-TB_1x02-1MP_P2.00mm_Horizontal` | `Connector:Conn_01x02_Pin` |
| `J3` | `Conn_01x04` | `Connector_PinHeader_2.54mm:PinHeader_1x04_P2.54mm_Vertical` | `Connector_Generic:Conn_01x04` |
| `J4` | `Conn_01x04` | `Connector_PinHeader_2.54mm:PinHeader_1x04_P2.54mm_Vertical` | `Connector_Generic:Conn_01x04` |
| `Q1` | `Q_NPN_BCE` | `Package_TO_SOT_SMD:SOT-23` | `Transistor_BJT:Q_NPN_BCE` |
| `R1` | `5.1k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `R2` | `5.1k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `R3` | `1k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `R4` | `1k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `R5` | `1.2k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `R6`–`R10` | `10k` (×5) | `Resistor_SMD:R_0805_2012Metric` | `Device:R` (boot-strapping resistors) |
| `R11` | `1k` | `Resistor_SMD:R_0805_2012Metric` | `Device:R` |
| `SW1` | `SW_Push` | `Button_Switch_Keyboard:SW_Cherry_MX_1.00u_PCB` | `Switch:SW_Push` |
| `U1` | `TP4056-42-ESOP8` | `Package_SO:SOIC-8-1EP_3.9x4.9mm_P1.27mm_EP2.41x3.3mm_ThermalVias` | `Battery_Management:TP4056-42-ESOP8` |
| `U2` | `AMS1117-3.3` | `Package_TO_SOT_SMD:SOT-223-3_TabPin2` | `Regulator_Linear:AMS1117-3.3` |
| `U3` | `ESP-12F` | `RF_Module:ESP-12E` | `RF_Module:ESP-12F` |

### PCB Layout Status & Discrepancy Note
- **PCB layout status:** `DeskBot_PCB.kicad_pcb` is **`79` bytes (empty)** — footprint placement and routing are **not yet started**.
- **Pin discrepancy to verify before routing:** `DeskBot_Final.ino` assigns `BUZZER_PIN = 12 (D6)` and `TOUCH_PIN = 14 (D5)`, whereas earlier PCB design notes place `BZ1` NPN driver on `GPIO14`. Confirm the schematic net connection on `Q1` base / `R11` before finalizing the PCB netlist.
- **OLED pin order (`J4`):** Verify `VCC/GND/SCL/SDA` vs `GND/VCC/SCL/SDA` against the physical 1.3" SH1106 module before ordering PCBs (`TBD`).
