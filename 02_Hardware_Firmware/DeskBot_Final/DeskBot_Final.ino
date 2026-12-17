#define MQTT_MAX_PACKET_SIZE 1024

#include <ESP8266WiFi.h>
#include <ESP8266WiFiMulti.h>
#include <ESP8266mDNS.h>
#include <WiFiUdp.h>
#include <ArduinoOTA.h>
#include <ESP8266httpUpdate.h>
#include <PubSubClient.h>
#include <ArduinoJson.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SH110X.h>
#include <LittleFS.h>
#include <ctype.h>
#include <time.h>
#include "secrets.h"

#ifndef OTA_PASSWORD
#define OTA_PASSWORD ""
#endif

// ==========================================
// --- BUILD & POWER OPTIONS ---
// ==========================================
#define FW_VERSION            "4.6"
#define DEBUG_SERIAL          1
#define USE_PERSISTENCE       1
#define USE_MFL_PROBE         0
#define AUTO_DIM              1
#define AUTO_SCREEN_OFF       0

#if DEBUG_SERIAL
  #define LOGF(...) Serial.printf(__VA_ARGS__)
#else
  #define LOGF(...) do {} while (0)
#endif

// ==========================================
// --- HARDWARE & DISPLAY SETUP ---
// ==========================================
#define WHITE SH110X_WHITE
#define BLACK SH110X_BLACK
#define SCREEN_WIDTH  128
#define SCREEN_HEIGHT 64
#define OLED_RESET    -1
Adafruit_SH1106G display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, OLED_RESET);

#define BUZZER_PIN        12 // D6
#define TOUCH_PIN         14 // D5
#define BATTERY_ADC_PIN   A0
#define BUZZER_IDLE_LEVEL HIGH

// Keep false until you wire A0 with voltage divider and calibrate empty/full ADC values.
// When false, battery percentage will NOT be computed or displayed as a real percentage;
// '--' is shown on OLED and Android cards to avoid misleading readings.
const bool  BATTERY_ADC_CALIBRATED = false;
const bool  BATTERY_ADC_ENABLED    = true;
const int   ADC_EMPTY_RAW = 520;
const int   ADC_FULL_RAW  = 860;
const float V_EMPTY = 3.20f;
const float V_FULL  = 4.20f;
static const float   LIPO_V[] = {4.20f, 4.11f, 4.02f, 3.95f, 3.87f, 3.84f, 3.80f, 3.77f, 3.73f, 3.69f, 3.61f, 3.20f};
static const uint8_t LIPO_P[] = { 100,   90,    80,    70,    60,    50,    40,    30,    20,    10,     5,     0   };

const uint8_t OLED_CONTRAST_NORMAL = 150;
const uint8_t OLED_CONTRAST_HIGH   = 255;
const uint8_t OLED_CONTRAST_ALERT  = 240;
const uint8_t OLED_CONTRAST_DIM    = 40;
const uint8_t OLED_CONTRAST_LOWBAT = 50;

// ==========================================
// --- NETWORK & AWS IOT CONFIG ---
// ==========================================
static const char* AWS_ENDPOINT  = "a21v06g95kktaa-ats.iot.us-east-1.amazonaws.com";
const uint16_t     AWS_PORT      = 8883;
const uint16_t     LAN_UDP_PORT  = 4210;
const long         TZ_OFFSET_SEC = 19800; // IST
const float        WIFI_TX_DBM   = 14.0f;

static const char AWS_CERT_CA[] PROGMEM = R"EOF(
-----BEGIN CERTIFICATE-----
MIIDQTCCAimgAwIBAgITBmyfz5m/jAo54vB4ikPmljZbyjANBgkqhkiG9w0BAQsF
ADA5MQswCQYDVQQGEwJVUzEPMA0GA1UEChMGQW1hem9uMRkwFwYDVQQDExBBbWF6
b24gUm9vdCBDQSAxMB4XDTE1MDUyNjAwMDAwMFoXDTM4MDExNzAwMDAwMFowOTEL
MAkGA1UEBhMCVVMxDzANBgNVBAoTBkFtYXpvbjEZMBcGA1UEAxMQQW1hem9uIFJv
b3QgQ0EgMTCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBALJ4gHHKeNXj
ca9HgFB0fW7Y14h29Jlo91ghYPl0hAEvrAIthtOgQ3pOsqTQNroBvo3bSMgHFzZM
9O6II8c+6zf1tRn4SWiw3te5djgdYZ6k/oI2peVKVuRF4fn9tBb6dNqcmzU5L/qw
IFAGbHrQgLKm+a/sRxmPUDgH3KKHOVj4utWp+UhnMJbulHheb4mjUcAwhmahRWa6
VOujw5H5SNz/0egwLX0tdHA114gk957EWW67c4cX8jJGKLhD+rcdqsq08p8kDi1L
93FcXmn/6pUCyziKrlA4b9v7LWIbxcceVOF34GfID5yHI9Y/QCB/IIDEgEw+OyQm
jgSubJrIqg0CAwEAAaNCMEAwDwYDVR0TAQH/BAUwAwEB/zAOBgNVHQ8BAf8EBAMC
AYYwHQYDVR0OBBYEFIQYzIU07LwMlJQuCFmcx7IQTgoIMA0GCSqGSIb3DQEBCwUA
A4IBAQCY8jdaQZChGsV2USggNiMOruYou6r4lK5IpDB/G/wkjUu0yKGX9rbxenDI
U5PMCCjjmCXPI6T53iHTfIUJrU6adTrCC2qJeHZERxhlbI1Bjjt/msv0tadQ1wUs
N+gDS63pYaACbvXy8MWy7Vu33PqUXHeeE6V/Uq2V8viTO96LXFvKWlJbYK8U90vv
o/ufQJVtMVT8QtPHRh8jrdkPSHCa2XV4cdFyQzR1bldZwgJcJmApzyMZFo6IQ6XU
5MsI+yMRQ+hDKXJioaldXgjUkK642M4UwtBV8ob2xJNDd2ZhwLnoQdeXeGADbkpy
rqXRfboQnoZsG4q5WTP468SQvvG5
-----END CERTIFICATE-----
)EOF";

static const char AWS_CERT_CRT[] PROGMEM = R"EOF(
-----BEGIN CERTIFICATE-----
MIIDWTCCAkGgAwIBAgIUd7Il1ri49s3DU0diTW3JlvBqhJYwDQYJKoZIhvcNAQEL
BQAwTTFLMEkGA1UECwxCQW1hem9uIFdlYiBTZXJ2aWNlcyBPPUFtYXpvbi5jb20g
SW5jLiBMPVNlYXR0bGUgU1Q9V2FzaGluZ3RvbiBDPVVTMB4XDTI2MDcyNzA1NTIx
NVoXDTQ5MTIzMTIzNTk1OVowHjEcMBoGA1UEAwwTQVdTIElvVCBDZXJ0aWZpY2F0
ZTCCASIwDQYJKoZIhvcNAQEBBQADggEPADCCAQoCggEBAKInyu8CAyHUUhQYvpkF
gN2nuFXM+AcigxeCAgluktDaY1/K8UwYF6uwtpsW5S4GfZ9WUpQcpGdgQXiwwMQl
EmNqKiyEFGcXXUmBsVQN4UriJyami6R5YhHeSsou/4IvV5ejfbqVkmMrZIN8kaCj
u/q53k3nlKO3g2b3Y4alprCnRaBBYyKGJw0Se7qHFO4TMftSi9KXLP6JFXh65IUu
sK+fs9PB7SPb4nqo0GMaPW6O+6s9z0sHdhTLvX5dML5DQfHQ4//gLDeqNPVMbYMB
kYX6TpX7SoApC0HhSdZzMk6Io2lSc3/3/0BRpoXsenYh0uKlcvC9GOx7iUtlSYZi
+1sCAwEAAaNgMF4wHwYDVR0jBBgwFoAU8xlYUCAMKUtPOMRQUlVdYHqFxMcwHQYD
VR0OBBYEFPwcX1gxHD3E3wl7YCrN2T8TI72GMAwGA1UdEwEB/wQCMAAwDgYDVR0P
AQH/BAQDAgeAMA0GCSqGSIb3DQEBCwUAA4IBAQBdxGyiJCkp3xVE3gACIlokk/OJ
WqrXnh0GIOy/GY1yS/3pDorDZ5Yjrtq67FcZb04bCvCHa7udtWKfIFIrrGw60X6K
xcO8HH/W8/497il3BSOkaE+qKEs836gtfk4JjyUg7w9uunvzEg8DSYoIJp7ebNGc
Eake2hO/B51TGlvTD5xE2cylu8hlxu3CqS4lzzYikcJ6sdtRFblhNUlyYko3wvz2
rG5yhn7hZzwpJto83kZEEEHDC0l3Xe2Hx3vPcFUtCEyVEWbJ4E67NBv5tsSk64GL
21dTapsfGhd3ZcgKVQy3LqIglMaMe3vev28lhYgVeb3kyBQ8snl+B7ERllTP
-----END CERTIFICATE-----
)EOF";

static const char AWS_CERT_PRIVATE[] PROGMEM = R"EOF(
-----BEGIN RSA PRIVATE KEY-----
MIIEowIBAAKCAQEAoifK7wIDIdRSFBi+mQWA3ae4Vcz4ByKDF4ICCW6S0NpjX8rx
TBgXq7C2mxblLgZ9n1ZSlBykZ2BBeLDAxCUSY2oqLIQUZxddSYGxVA3hSuInJqaL
pHliEd5Kyi7/gi9Xl6N9upWSYytkg3yRoKO7+rneTeeUo7eDZvdjhqWmsKdFoEFj
IoYnDRJ7uocU7hMx+1KL0pcs/okVeHrkhS6wr5+z08HtI9vieqjQYxo9bo77qz3P
Swd2FMu9fl0wvkNB8dDj/+AsN6o09UxtgwGRhfpOlftKgCkLQeFJ1nMyToijaVJz
f/f/QFGmhex6diHS4qVy8L0Y7HuJS2VJhmL7WwIDAQABAoIBACOaIwco5PEngcHh
0O8d8zY3XdSQxSAj5q5hn/rcKSXr3QeqMiJn48KRcPZKJ5VcXXZ/aHAWfc4opxdN
j3VBQnFLXOkbMrOTwKqj7AAtb/qV/syQonZBJFQR/0+20+iMZmnnvnIZ5uMZIt9v
mTWw3VPmPTXTk6ICZ7pStKpacme0aK+ZedWxNC44ZwAlkcSpKoAwNAsv+pvXyKtq
Q/IGk2zqE+WgPTlN3ZJpXmzD6wtn0I/S3NbzL5753/2hNTUxmmkHXgAU7Scj0YYa
Hfem4DHFJrMp3d0j27NCb/4YGXT1abQWV5tBB1bP4d/RG5jreTKsMfLPYcONtPAl
db/u3LkCgYEAzV6w3mVV488wE6cK1u9VfY5jSixmwdX6SoLOhz9DksBYuQTFXsMj
cu34dru3LHMecYafWH6N0Zv49Pd5hCynIITMmFEhIQ15X+1XLm3vmvfZzhgDc5TJ
Mm87/oR7NjlsP4QgFpdWPzJ4FAO0nWH9mwB8ZNDQumde2Bu4WGc4y88CgYEAyiHA
LII1nsDD32SfIe8ahPzId5Xta3/oCwFKzs/86wZci9TNSYP7OgvGDv+3C4O0ybND
PGSb08tLmuafBSUV/Z5Nhj5psbn2m2NyldrcDtjBbyzrGbVGmpYnD1qT/MZ5sbSy
V3jEJe4o1qMdYfZALym+77ga1H7k/xRXRz4lfrUCgYEAluqezs9o7p+ylL6MGKaI
DFw2WquGV6sG4vp9CqZS4eS3Tj9TSu/bfPmjPJ11XhS6qnJjZoSZcw9LQ7kYcyjd
J+hu8P+teLyOFRA0oMno6dh5FhpPbwBHWeikDcUNRiusgIB3lCJiHs7Xrt2KPJ1l
4CHbR7qrqE+OQwEb1tsDwcECgYAguUoVapcntml/lxi0M7OFaC9EPP+M8c4tSe5E
gSOfIQ6GjNMXXcikYxeTgg6uTIpORTlTY65eoYEB+OgxuwlOX/yJCT2vSj4Edhss
65vIw4q9ZvZA2Tou+LQmJjHjMHavMGPXCXQn9+CgrxOosmc9u3Jv+MxPLqQAL9jZ
bdRAKQKBgC0WWdP9TrRJUQjYguG9H9aFAij+Zx6iTLk+uI+Y7E531TMJhSoNSD5P
DjCdYkd+M9xt+EJJbs/yVHEbZbhwvfaFhQdE3WDtCTrWfiVbbjQRXGNjr46Ah5/t
DSXQkUch52z9Jy2q1Zo8uX08YCZKqieF647ejf+jTWkKuim/irRs
-----END RSA PRIVATE KEY-----
)EOF";

#define T_POSTURE   "deskbot/posture/live"
#define T_NOTIF     "deskbot/notifications/stream"
#define T_DND       "deskbot/settings/dnd"
#define T_INTERVALS "deskbot/settings/intervals"
#define T_TASKS     "deskbot/tasks/sync"
#define T_TIMETABLE "deskbot/timetable/sync"
#define T_CMD       "deskbot/device/cmd"
#define T_WATER_ACK "deskbot/device/water_ack"
#define T_EVENTS    "deskbot/device/events"
#define T_STATE     "deskbot/device/state"
#define T_OTA_TRIGGER "deskbot/ota/trigger"
#define T_OTA_STATUS  "deskbot/ota/status"

// ==========================================
// --- TIMING CONSTANTS ---
// ==========================================
const unsigned long FEED_TIMEOUT_MS   = 45000UL;
const unsigned long NOTIF_SHOW_MS     = 5500UL;
const unsigned long NOTIF_DEDUPE_MS   = 4000UL;
const long          NOTIF_MAX_AGE_S   = 90;
const unsigned long WATER_TIMEOUT_MS  = 45000UL;
const unsigned long WATER_RETRY_MS    = 10UL * 60000UL;
const unsigned long WATER_OK_MS       = 1500UL;
const unsigned long EYE_BREAK_MS      = 20000UL;
const unsigned long MENU_IDLE_MS      = 15000UL;
const unsigned long DIM_AFTER_MS      = 90000UL;
const unsigned long ALARM_COOLDOWN_MS = 10000UL;
const unsigned long STATE_PUBLISH_MS  = 300000UL;
const unsigned long OTA_WINDOW_MS     = 600000UL;

const unsigned long TOUCH_DEBOUNCE_MS = 30UL;
const unsigned long LONG_PRESS_MS     = 1000UL;
const unsigned long MULTI_TAP_MS      = 350UL;

// ==========================================
// --- DATA TYPES ---
// ==========================================
enum PostureState : uint8_t { PS_UNKNOWN = 0, PS_GOOD, PS_SLOUCH, PS_AWAY, PS_PHONE, PS_DROWSY };
enum Mode         : uint8_t { MODE_HOME = 0, MODE_TIMER_SET, MODE_TIMER_RUN, MODE_EYE };
enum Overlay      : uint8_t { OV_NONE = 0, OV_NOTIF, OV_WATER, OV_WATER_OK };
enum DevEventType : uint8_t { EV_WATER_ACK = 0, EV_WATER_REMINDER, EV_WATER_MISSED };

struct Note      { uint16_t f; uint16_t ms; };
struct Notif     { char src[12]; char sender[16]; char msg[40]; };
struct Task      { char title[24]; char cat[8]; bool done; };
struct SchedItem { int8_t day; uint8_t hour; uint8_t minute; char title[22]; };
struct DevEvent  { uint8_t type; uint32_t ts; };
struct TouchEv   { bool down; bool longPress; uint8_t taps; };

// ==========================================
// --- GLOBAL STATE ---
// ==========================================
ESP8266WiFiMulti wifiMulti;
WiFiUDP          lanUdp;
WiFiClientSecure net;
BearSSL::X509List cert(AWS_CERT_CRT);
BearSSL::PrivateKey key(AWS_CERT_PRIVATE);
BearSSL::X509List rootCA(AWS_CERT_CA);
PubSubClient     client(net);

bool     isDND = false;
bool     buzzerEnabled = true;
bool     contrastHigh = false;
uint32_t eyeCareInterval   = 20UL * 60000UL;
uint32_t hydrationInterval = 45UL * 60000UL;

PostureState  postureState = PS_UNKNOWN;
int           currentFocusScore = 100;
unsigned long stateSince = 0, lastPostureRx = 0, lastLanUdpRx = 0, lastViolationTime = 0;
bool          feedFresh = false;
int           phoneStrikes = 0;
unsigned long lastAlarmAt[6];
uint8_t       nagCount = 0;
unsigned long nextNagAt = 0;

const uint8_t MAX_TASKS = 6, MAX_SCHED = 10;
Task      tasks[MAX_TASKS];
uint8_t   taskCount = 0;
bool      tasksSynced = false;
SchedItem sched[MAX_SCHED];
uint8_t   schedCount = 0;
char      nextEvTitle[22] = "No synced events";
char      nextEvClock[8]  = "PHONE";
long      nextEvInMin = -1;

const uint8_t NOTIF_Q = 3;
Notif         notifQ[NOTIF_Q];
uint8_t       nqHead = 0, nqCount = 0;
Notif         curNotif;
char          lastNotifSender[16] = "", lastNotifMsg[40] = "";
unsigned long lastNotifAt = 0;

const uint8_t EVQ = 6;
DevEvent      evq[EVQ];
uint8_t       evHead = 0, evCount = 0;

Mode          mode = MODE_HOME;
Overlay       overlay = OV_NONE;
unsigned long modeStart = 0, overlayStart = 0, overlayDur = 0, nextWaterChime = 0;
uint8_t       uiMode = 0;
unsigned long lastMenuTouch = 0;
unsigned long timerDuration = 0, timerStart = 0;
unsigned long lastEyeCareTime = 0, lastHydrationTime = 0;
uint8_t       hydrationMisses = 0;
bool          isOverridden = false;
uint8_t       overrideType = 0;
unsigned long overrideEnd = 0;

bool          displayOn = true;
uint8_t       contrastNow = 0;
bool          dimmed = false;
unsigned long lastActivityMs = 0, nextFrameAt = 0;

bool          touchRaw = false, touchPressed = false, touchLongFired = false, touchSwallow = false;
unsigned long touchRawChange = 0, touchPressStart = 0, touchLastRelease = 0;
uint8_t       tapAccum = 0;

int           batteryPct = -1;
const float SW_BAT_USABLE_MAH = 1750.0f;
float swRemMah = 1750.0f;
unsigned long lastSwBatMs = 0;
int           lastAdcRaw = 0;
float         batVoltSmoothed = 0;
unsigned long nextBatSample = 0;
bool          lowBatWarned15 = false, lowBatWarned5 = false;

bool          wifiWasUp = false, timeSynced = false, sntpStarted = false, udpStarted = false;
bool          otaBegun = false, tlsPrepared = false, mqttWasUp = false;
enum OtaState : uint8_t {
  OTA_STATE_IDLE = 0,
  OTA_STATE_WINDOW_OPEN,
  OTA_STATE_UPDATING,
  OTA_STATE_SUCCESS,
  OTA_STATE_ERROR
};
OtaState      otaState = OTA_STATE_IDLE;
int           otaProgressPct = 0;
unsigned int  otaBytesReceived = 0;
unsigned int  otaBytesTotal = 0;
unsigned long otaErrorDisplayUntil = 0;
unsigned long wifiRetryAt = 0, mqttRetryAt = 0, otaUntil = 0, nextStatePublish = 0;
uint32_t      wifiBackoffMs = 15000UL, mqttBackoffMs = 12000UL;
bool          statePublishPending = false;
char          deviceIP[16] = "OFFLINE";
char          resetReason[28] = "?";
bool          rebootPending = false;
unsigned long rebootAt = 0;
unsigned long lastStatePublishedMs = 0;
const char* otaStatusStr(OtaState s) {
  switch (s) {
    case OTA_STATE_WINDOW_OPEN: return "window_open";
    case OTA_STATE_UPDATING:    return "downloading";
    case OTA_STATE_SUCCESS:     return "rebooting";
    case OTA_STATE_ERROR:       return "error";
    default:                    return "idle";
  }
}
bool isUsbPowerPresent() {
  // When A0 battery sensing is uncalibrated/disabled, DeskBot operates on USB bench power.
  // Once BATTERY_ADC_CALIBRATED is enabled on PCB, wire VBUS_SENSE or check >= 4.15V / USB flag.
  return !BATTERY_ADC_CALIBRATED || !BATTERY_ADC_ENABLED;
}
bool isOtaPowerSafe() {
  if (!BATTERY_ADC_CALIBRATED) return isUsbPowerPresent();
  return isUsbPowerPresent() || (batteryPct >= 30);
}

bool          cfgDirty = false, fsReady = false;
unsigned long cfgSaveAt = 0;
#define CFG_PATH "/deskbot.json"

float         lookX = 0, lookY = 0, tgtLookX = 0, tgtLookY = 0, squish = 0, tgtSquish = 0;
uint8_t       blinkPhase = 0;
bool          doubleBlink = false;
unsigned long lastLookChange = 0, lastBlink = 0, nextLookDelay = 3000;

static const char* DAY3[] = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
static const char* MON3[] = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};

// ==========================================
// --- NON-BLOCKING SOUND ENGINE ---
// ==========================================
#define N_A5 880
#define N_C6 1047
#define N_D6 1175
#define N_E6 1319
#define N_G6 1568
#define N_A6 1760
#define N_C7 2093
#define N_D7 2349
#define N_E7 2637
#define N_G7 3136

static const Note SND_BOOT[]        = {{N_C6,70},{N_E6,70},{N_G6,70},{N_C7,150}};
static const Note SND_LINK[]        = {{N_G6,45},{N_C7,70}};
static const Note SND_NOTIF[]       = {{N_G6,70},{N_C7,120}};
static const Note SND_HYDRATE[]     = {{N_C7,70},{0,40},{N_E7,70},{0,40},{N_G7,140}};
static const Note SND_HYDRATE_NAG[] = {{N_C7,60},{N_E7,110}};
static const Note SND_WATER_OK[]    = {{N_C7,50},{N_E7,50},{N_G7,120}};
static const Note SND_EYE_START[]   = {{N_A6,80},{0,50},{N_A6,80}};
static const Note SND_EYE_DONE[]    = {{N_E6,70},{N_C7,110}};
static const Note SND_SLOUCH[]      = {{N_E6,95},{N_D6,95},{N_C6,95},{N_A5,160},{0,50},{N_A5,180}};
static const Note SND_PHONE[]       = {{N_A6,75},{N_E6,75},{N_A6,75},{N_E6,75},{N_A6,130}};
static const Note SND_DROWSY[]      = {{N_C7,85},{N_E7,85},{N_G7,85},{0,50},{N_C7,85},{N_E7,85},{N_G7,170}};
static const Note SND_GOOD[]        = {{N_G6,80},{N_C7,140}};
static const Note SND_TICK[]        = {{N_C7,18}};
static const Note SND_CONFIRM[]     = {{N_C6,60},{N_G6,90}};
static const Note SND_TIMER_START[] = {{N_G6,60},{N_C7,100}};
static const Note SND_TIMER_DONE[]  = {{N_C7,90},{N_E7,90},{N_G7,90},{0,120},{N_C7,90},{N_E7,90},{N_G7,90},{0,120},{N_C7,90},{N_E7,90},{N_G7,200}};
static const Note SND_DND_ON[]      = {{N_G6,70},{N_C6,110}};
static const Note SND_DND_OFF[]     = {{N_C6,70},{N_G6,110}};
static const Note SND_CFG[]         = {{1800,30}};
static const Note SND_SHY[]         = {{N_G6,60},{N_C7,90}};
static const Note SND_GLITCH[]      = {{2000,30},{900,30},{3000,30},{700,30},{2500,30},{1200,40}};
static const Note SND_DIZZY[]       = {{1000,45},{900,45},{800,45},{700,45},{600,45},{500,45},{400,180}};
static const Note SND_LOWBAT[]      = {{N_E6,120},{0,60},{N_A5,200}};

struct AudioEngine { const Note* n; uint8_t len, idx, prio, phase; uint16_t gapMs; unsigned long until; bool active; };
AudioEngine audio = {nullptr, 0, 0, 0, 0, 0, 0, false};

#define PLAY(arr, prio) playMelody((arr), (uint8_t)(sizeof(arr) / sizeof((arr)[0])), (prio))

// ==========================================
// --- FORWARD DECLARATIONS ---
// ==========================================
void wakeDisplay(unsigned long now);
void applyContrast();
void setPosture(PostureState next, unsigned long now);
void queueEvent(uint8_t type);
void markCfgDirty(unsigned long now);
void refreshUpcomingEvent();
void clearOverride();
void openOtaWindow(unsigned long now);
void updateBattery(unsigned long now);

// ==========================================
// --- HELPERS ---
// ==========================================
static inline bool due(unsigned long now, unsigned long at) { return (long)(now - at) >= 0; }

void copyAscii(char* dst, size_t cap, const char* src) {
  if (cap == 0) return;
  size_t o = 0;
  bool lastWasMulti = false;
  if (src) {
    for (size_t i = 0; src[i] && o + 1 < cap; i++) {
      uint8_t c = (uint8_t)src[i];
      if (c >= 32 && c < 127) { dst[o++] = (char)c; lastWasMulti = false; }
      else if (c >= 0xC0) { if (!lastWasMulti) dst[o++] = '?'; lastWasMulti = true; }
      else if (c == '\n' || c == '\r' || c == '\t') { if (o > 0 && dst[o - 1] != ' ') dst[o++] = ' '; lastWasMulti = false; }
    }
  }
  dst[o] = 0;
}

void wrap2(const char* s, char* l1, char* l2, int w) {
  int n = (int)strlen(s);
  if (n <= w) { strcpy(l1, s); l2[0] = 0; return; }
  int cut = w;
  while (cut > w / 2 && s[cut] != ' ') cut--;
  if (s[cut] != ' ') cut = w;
  strncpy(l1, s, cut); l1[cut] = 0;
  const char* r = s + cut;
  if (*r == ' ') r++;
  strncpy(l2, r, w); l2[w] = 0;
  if ((int)strlen(r) > w) l2[w - 1] = '.';
}

void formatEta(long minutes, char* out, size_t cap) {
  if (minutes <= 0)        snprintf(out, cap, "now");
  else if (minutes < 60)   snprintf(out, cap, "in %ldm", minutes);
  else if (minutes < 1440) { long h = minutes / 60, m = minutes % 60; if (m) snprintf(out, cap, "in %ldh%ldm", h, m); else snprintf(out, cap, "in %ldh", h); }
  else                     snprintf(out, cap, "in %ldd", minutes / 1440);
}

void refreshIpString() {
  if (WiFi.status() == WL_CONNECTED) {
    IPAddress ip = WiFi.localIP();
    snprintf(deviceIP, sizeof(deviceIP), "%d.%d.%d.%d", ip[0], ip[1], ip[2], ip[3]);
  } else {
    strcpy(deviceIP, "OFFLINE");
  }
}

bool soundAllowed() { return buzzerEnabled && !isDND; }

void audioStop() {
  noTone(BUZZER_PIN);
  digitalWrite(BUZZER_PIN, BUZZER_IDLE_LEVEL);
  audio.active = false;
}

void audioStartNote() {
  if (audio.idx >= audio.len) { audioStop(); return; }
  Note nt = audio.n[audio.idx];
  unsigned long now = millis();
  if (nt.f == 0) {
    noTone(BUZZER_PIN);
    digitalWrite(BUZZER_PIN, BUZZER_IDLE_LEVEL);
    audio.phase = 2;
    audio.until = now + nt.ms;
  } else {
    tone(BUZZER_PIN, nt.f);
    uint16_t gap = nt.ms / 6;
    if (gap > 8) gap = 8;
    audio.gapMs = gap;
    audio.phase = 0;
    audio.until = now + (nt.ms - gap);
  }
}

void playMelody(const Note* n, uint8_t len, uint8_t prio) {
  if (!soundAllowed()) return;
  if (audio.active && prio < audio.prio) return;
  if (audio.active) noTone(BUZZER_PIN);
  audio.n = n; audio.len = len; audio.idx = 0; audio.prio = prio; audio.active = true;
  audioStartNote();
}

void audioUpdate() {
  if (!audio.active) return;
  unsigned long now = millis();
  if (!due(now, audio.until)) return;
  if (audio.phase == 0) {
    noTone(BUZZER_PIN);
    digitalWrite(BUZZER_PIN, BUZZER_IDLE_LEVEL);
    audio.phase = 1;
    audio.until = now + audio.gapMs;
  } else {
    audio.idx++;
    audioStartNote();
  }
}

// ==========================================
// --- BATTERY TELEMETRY ---
// ==========================================
int voltsToPercent(float v) {
  const int n = (int)(sizeof(LIPO_V) / sizeof(LIPO_V[0]));
  if (v >= LIPO_V[0]) return 100;
  if (v <= LIPO_V[n - 1]) return 0;
  for (int i = 0; i < n - 1; i++) {
    if (v <= LIPO_V[i] && v >= LIPO_V[i + 1]) {
      float f = (v - LIPO_V[i + 1]) / (LIPO_V[i] - LIPO_V[i + 1]);
      return (int)(LIPO_P[i + 1] + f * (LIPO_P[i] - LIPO_P[i + 1]) + 0.5f);
    }
  }
  return 0;
}

void updateBattery(unsigned long now) {
  if (BATTERY_ADC_CALIBRATED && BATTERY_ADC_ENABLED) {
    if (lastAdcRaw < 0 || lastAdcRaw > 1020) {
      batteryPct = -1;
      LOGF("[BAT] raw=%d (rail_pegged) usb=%d pct=-1\n", lastAdcRaw, isUsbPowerPresent() ? 1 : 0);
      return;
    }
    batteryPct = voltsToPercent(batVoltSmoothed);
    LOGF("[BAT] raw=%d v=%.2f pct=%d\n", lastAdcRaw, (double)batVoltSmoothed, batteryPct);
  } else {
    if (lastSwBatMs == 0) lastSwBatMs = now;
    unsigned long dtMs = now - lastSwBatMs;
    lastSwBatMs = now;
    float dtHours = (float)dtMs / 3600000.0f;
    bool busy = (otaState == OTA_STATE_UPDATING) || (overlay != OV_NONE);
    float drawMa = busy ? 108.6f : 31.2f;
    if (!isUsbPowerPresent() && dtHours > 0.0f && dtHours < 1.0f) {
      swRemMah -= drawMa * dtHours;
      if (swRemMah < 0.0f) swRemMah = 0.0f;
    }
    batteryPct = (int)lroundf((swRemMah / SW_BAT_USABLE_MAH) * 100.0f);
    if (batteryPct < 0) batteryPct = 0;
    if (batteryPct > 100) batteryPct = 100;
    LOGF("[BAT] sw_only rem=%.1f/%.1fmAh usb=%d pct=%d\n", (double)swRemMah, (double)SW_BAT_USABLE_MAH, isUsbPowerPresent() ? 1 : 0, batteryPct);
  }
  if (batteryPct >= 0 && batteryPct <= 15 && !lowBatWarned15) { lowBatWarned15 = true; PLAY(SND_LOWBAT, 3); }
  else if (batteryPct > 20) { lowBatWarned15 = false; lowBatWarned5 = false; }
  if (batteryPct >= 0 && batteryPct <= 5  && !lowBatWarned5)  { lowBatWarned5  = true; PLAY(SND_LOWBAT, 3); }
}

// ==========================================
// --- PERSISTENCE (LittleFS) ---
// ==========================================
void setDefaultTasks() {
  strcpy(tasks[0].title, "Review Cloud Notes"); strcpy(tasks[0].cat, "CLOUD");  tasks[0].done = false;
  strcpy(tasks[1].title, "Hydrate & Stretch");  strcpy(tasks[1].cat, "HEALTH"); tasks[1].done = true;
  strcpy(tasks[2].title, "Test OTA & Alerts");  strcpy(tasks[2].cat, "DEV");    tasks[2].done = false;
  taskCount = 3;
  tasksSynced = false;
}

void markCfgDirty(unsigned long now) { cfgDirty = true; cfgSaveAt = now + 3000UL; }

void loadConfig() {
#if USE_PERSISTENCE
  fsReady = LittleFS.begin();
  if (!fsReady) { LOGF("[FS] mount failed\n"); return; }
  File f = LittleFS.open(CFG_PATH, "r");
  if (!f) return;
  JsonDocument d;
  if (deserializeJson(d, f)) { f.close(); return; }
  f.close();

  int eyeM = d["eye"] | 0;
  if (eyeM >= 5 && eyeM <= 120) eyeCareInterval = (uint32_t)eyeM * 60000UL;
  int h2oM = d["water"] | 0;
  if (h2oM >= 10 && h2oM <= 240) hydrationInterval = (uint32_t)h2oM * 60000UL;
  if (d["buz"].is<bool>()) buzzerEnabled = d["buz"].as<bool>();
  if (d["hi"].is<bool>())  contrastHigh  = d["hi"].as<bool>();

  JsonArray ta = d["tasks"].as<JsonArray>();
  if (!ta.isNull() && ta.size() > 0) {
    taskCount = 0;
    for (JsonObject o : ta) {
      if (taskCount >= MAX_TASKS) break;
      copyAscii(tasks[taskCount].title, sizeof(tasks[0].title), o["t"] | "Task");
      copyAscii(tasks[taskCount].cat,   sizeof(tasks[0].cat),   o["c"] | "FOCUS");
      tasks[taskCount].done = o["d"] | false;
      taskCount++;
    }
    tasksSynced = true;
  }
  JsonArray sa = d["sched"].as<JsonArray>();
  if (!sa.isNull() && sa.size() > 0) {
    schedCount = 0;
    for (JsonObject o : sa) {
      if (schedCount >= MAX_SCHED) break;
      sched[schedCount].day    = (int8_t)(o["d"] | -1);
      sched[schedCount].hour   = (uint8_t)(o["h"] | 9);
      sched[schedCount].minute = (uint8_t)(o["m"] | 0);
      copyAscii(sched[schedCount].title, sizeof(sched[0].title), o["t"] | "Event");
      schedCount++;
    }
  }
#endif
}

void saveConfigIfDirty(unsigned long now) {
#if USE_PERSISTENCE
  if (!cfgDirty || !due(now, cfgSaveAt) || !fsReady) return;
  cfgDirty = false;
  File f = LittleFS.open(CFG_PATH, "w");
  if (!f) return;
  JsonDocument d;
  d["eye"]   = (int)(eyeCareInterval / 60000UL);
  d["water"] = (int)(hydrationInterval / 60000UL);
  d["buz"]   = buzzerEnabled;
  d["hi"]    = contrastHigh;
  JsonArray ta = d["tasks"].to<JsonArray>();
  for (uint8_t i = 0; i < taskCount; i++) {
    JsonObject o = ta.add<JsonObject>();
    o["t"] = tasks[i].title; o["c"] = tasks[i].cat; o["d"] = tasks[i].done;
  }
  JsonArray sa = d["sched"].to<JsonArray>();
  for (uint8_t i = 0; i < schedCount; i++) {
    JsonObject o = sa.add<JsonObject>();
    o["d"] = sched[i].day; o["h"] = sched[i].hour; o["m"] = sched[i].minute; o["t"] = sched[i].title;
  }
  serializeJson(d, f);
  f.close();
#endif
}

// ==========================================
// --- DISPLAY POWER & QUEUES ---
// ==========================================
uint8_t baseContrast() { return contrastHigh ? OLED_CONTRAST_HIGH : OLED_CONTRAST_NORMAL; }

void applyContrast() {
  uint8_t target = baseContrast();
  if (overlay != OV_NONE) target = OLED_CONTRAST_ALERT;
  else if (dimmed) target = OLED_CONTRAST_DIM;
  if (batteryPct >= 0 && batteryPct <= 15 && target > OLED_CONTRAST_LOWBAT && overlay == OV_NONE) target = OLED_CONTRAST_LOWBAT;
  if (target != contrastNow) { display.setContrast(target); contrastNow = target; }
}

void setDisplayPower(bool on) {
  if (on == displayOn) return;
  display.oled_command(on ? SH110X_DISPLAYON : SH110X_DISPLAYOFF);
  displayOn = on;
  if (on) nextFrameAt = 0;
}

void wakeDisplay(unsigned long now) {
  lastActivityMs = now;
  dimmed = false;
  setDisplayPower(true);
  applyContrast();
}

void clearOverride() {
  isOverridden = false;
  display.invertDisplay(false);
}

bool pushNotif(const char* src, const char* sender, const char* msg, unsigned long now) {
  if (lastNotifAt != 0 && (now - lastNotifAt) < NOTIF_DEDUPE_MS &&
      !strcmp(sender, lastNotifSender) && !strcmp(msg, lastNotifMsg)) return false;
  strncpy(lastNotifSender, sender, sizeof(lastNotifSender) - 1); lastNotifSender[sizeof(lastNotifSender) - 1] = 0;
  strncpy(lastNotifMsg, msg, sizeof(lastNotifMsg) - 1);          lastNotifMsg[sizeof(lastNotifMsg) - 1] = 0;
  lastNotifAt = now;

  if (nqCount == NOTIF_Q) { nqHead = (nqHead + 1) % NOTIF_Q; nqCount--; }
  Notif& n = notifQ[(nqHead + nqCount) % NOTIF_Q];
  copyAscii(n.src, sizeof(n.src), src);
  copyAscii(n.sender, sizeof(n.sender), sender);
  copyAscii(n.msg, sizeof(n.msg), msg);
  nqCount++;
  return true;
}

bool popNotif(Notif& out) {
  if (nqCount == 0) return false;
  out = notifQ[nqHead];
  nqHead = (nqHead + 1) % NOTIF_Q;
  nqCount--;
  return true;
}

void queueEvent(uint8_t type) {
  uint32_t ts = timeSynced ? (uint32_t)time(nullptr) : 0;
  if (evCount == EVQ) { evHead = (evHead + 1) % EVQ; evCount--; }
  evq[(evHead + evCount) % EVQ] = {type, ts};
  evCount++;
}

void flushEvents() {
  uint8_t sent = 0;
  while (evCount > 0 && sent < 2 && client.connected()) {
    DevEvent e = evq[evHead];
    char buf[160];
    bool ok;
    if (e.type == EV_WATER_ACK) {
      snprintf(buf, sizeof(buf), "{\"ack\":true,\"event\":\"WATER_DRANK\",\"source\":\"capacitive_touch\",\"timestamp\":%lu,\"ts\":%lu}",
               (unsigned long)e.ts, (unsigned long)e.ts);
      ok = client.publish(T_WATER_ACK, buf);
    } else {
      snprintf(buf, sizeof(buf), "{\"v\":1,\"event\":\"%s\",\"ts\":%lu}",
               e.type == EV_WATER_REMINDER ? "WATER_REMINDER" : "WATER_MISSED", (unsigned long)e.ts);
      ok = client.publish(T_EVENTS, buf);
    }
    if (!ok) break;
    evHead = (evHead + 1) % EVQ;
    evCount--;
    sent++;
  }
}

void publishState(bool force = false) {
  if (!client.connected()) return;
  unsigned long now = millis();
  if (!force && lastStatePublishedMs != 0 && (now - lastStatePublishedMs) < 2000UL) {
    return; // Rate-limit routine state broadcasts
  }
  lastStatePublishedMs = now;
  char buf[352];
  snprintf(buf, sizeof(buf),
           "{\"v\":1,\"online\":true,\"fw\":\"%s\",\"bat\":%d,\"batCalibrated\":%s,\"usb\":%s,\"dnd\":%s,\"buzzer\":%s,\"rssi\":%d,\"feed\":%s,\"heap\":%u,\"reset\":\"%s\",\"ota\":\"%s\",\"upd\":{\"s\":\"%s\",\"pct\":%d},\"ip\":\"%s\"}",
           FW_VERSION,
           BATTERY_ADC_CALIBRATED ? batteryPct : -1,
           BATTERY_ADC_CALIBRATED ? "true" : "false",
           isUsbPowerPresent() ? "true" : "false",
           isDND ? "true" : "false",
           buzzerEnabled ? "true" : "false",
           (int)WiFi.RSSI(),
           feedFresh ? "true" : "false",
           (unsigned)ESP.getFreeHeap(),
           resetReason,
           (otaBegun && !due(now, otaUntil)) ? "active" : "idle",
           otaStatusStr(otaState),
           otaProgressPct,
           deviceIP);
  client.publish(T_STATE, buf);
}

void publishOtaStatus(const char* requestId, const char* status, int pct, const char* err = "") {
  if (!client.connected()) return;
  char buf[224];
  snprintf(buf, sizeof(buf),
           "{\"requestId\":\"%s\",\"s\":\"%s\",\"pct\":%d,\"fw\":\"%s\",\"err\":\"%s\"}",
           requestId ? requestId : "",
           status,
           pct,
           FW_VERSION,
           err ? err : "");
  client.publish(T_OTA_STATUS, buf);
}

// ==========================================
// --- POSTURE, PENALTY ALARMS & MQTT ---
// ==========================================
PostureState parsePosture(const char* s) {
  if (!s || !s[0]) return PS_UNKNOWN;
  char low[32];
  size_t i = 0;
  for (; s[i] && i < sizeof(low) - 1; i++) {
    low[i] = (char)tolower((unsigned char)s[i]);
  }
  low[i] = 0;

  if (strstr(low, "drows") || strstr(low, "sleep")) return PS_DROWSY;
  if (strstr(low, "slouch") || strstr(low, "bad"))  return PS_SLOUCH;
  if (strstr(low, "phone") || strstr(low, "distr")) return PS_PHONE;
  if (strstr(low, "away") || strstr(low, "absent") || strstr(low, "not at")) return PS_AWAY;
  if (strstr(low, "good") || strstr(low, "ok") || strstr(low, "focus")) return PS_GOOD;
  return PS_UNKNOWN;
}

const char* postureLabel(PostureState p) {
  switch (p) {
    case PS_GOOD:   return "Good Posture";
    case PS_SLOUCH: return "Slouching";
    case PS_AWAY:   return "Not At Desk";
    case PS_PHONE:  return "Phone";
    case PS_DROWSY: return "Drowsy";
    default:        return "Unknown";
  }
}

static inline bool isPenalty(PostureState p) { return p == PS_SLOUCH || p == PS_PHONE || p == PS_DROWSY; }

unsigned long nagInterval(PostureState p) { return p == PS_PHONE ? 12000UL : (p == PS_DROWSY ? 10000UL : 20000UL); }
uint8_t       nagMax(PostureState p)      { return p == PS_PHONE ? 5 : (p == PS_DROWSY ? 6 : 4); }

void playPenalty(PostureState p) {
  if (p == PS_SLOUCH)      PLAY(SND_SLOUCH, 3);
  else if (p == PS_PHONE)  PLAY(SND_PHONE, 3);
  else if (p == PS_DROWSY) PLAY(SND_DROWSY, 3);
}

void setPosture(PostureState next, unsigned long now) {
  if (next == PS_UNKNOWN) return;
  bool stateChanged = (next != postureState);
  PostureState prev = postureState;
  unsigned long prevSince = stateSince;

  if (stateChanged) {
    postureState = next;
    stateSince = now;
    nagCount = 0;

    if (prev == PS_AWAY) {
      unsigned long away = now - prevSince;
      if (away >= EYE_BREAK_MS) lastEyeCareTime = now; else lastEyeCareTime += away;
      lastHydrationTime += away;
    }
  }

  wakeDisplay(now);

  if (isPenalty(next)) {
    // Ensure home screen is active and visible so penalty animation always shows
    mode = MODE_HOME;
    uiMode = 0;
    clearOverride();
    nextFrameAt = 0;

    if (stateChanged || (now - lastAlarmAt[next]) >= ALARM_COOLDOWN_MS) {
      if (stateChanged) {
        lastViolationTime = now;
        if (next == PS_PHONE) phoneStrikes++;
        nextNagAt = now + nagInterval(next);
      }
      playPenalty(next);
      lastAlarmAt[next] = now;
    }
  } else if (stateChanged && next == PS_GOOD && isPenalty(prev) && (now - prevSince) >= 4000UL && overlay == OV_NONE) {
    PLAY(SND_GOOD, 2);
  }
}

void setDND(bool v, unsigned long now) {
  if (isDND == v) return;
  isDND = v;
  if (!v) PLAY(SND_DND_OFF, 2);
  statePublishPending = true;
  (void)now;
}

void handlePosture(JsonDocument& doc, unsigned long now) {
  const char* p = doc["posture"] | (doc["state"] | (doc["status"] | (doc["label"] | "")));
  if (!p[0]) return;
  if (!doc["focusScore"].isNull())        currentFocusScore = constrain((int)doc["focusScore"].as<float>(), 0, 100);
  else if (!doc["focus_score"].isNull()) currentFocusScore = constrain((int)doc["focus_score"].as<float>(), 0, 100);
  lastPostureRx = now;
  if (!feedFresh) { feedFresh = true; statePublishPending = true; }
  PostureState mapped = parsePosture(p);
  LOGF("[POSTURE] rx='%s' -> state=%u\n", p, (unsigned)mapped);
  setPosture(mapped, now);
}

void handleNotification(JsonDocument& doc, unsigned long now) {
  long ts = doc["ts"] | 0L;
  if (ts > 1700000000L && timeSynced) {
    long age = (long)time(nullptr) - ts;
    if (age > NOTIF_MAX_AGE_S) { LOGF("[NOTIF] dropped stale (%ld s)\n", age); return; }
  }
  const char* src = doc["source"] | "WhatsApp";
  const char* sender = doc["sender"] | "DeskBot";
  const char* msg = doc["msg"] | "";
  if (!msg[0]) return;
  pushNotif(src, sender, msg, now);
}

void handleIntervals(JsonDocument& doc, unsigned long now) {
  bool changed = false;
  int eyeM = doc["eyeIntervalMin"] | (doc["eyeInterval"] | 0);
  if (eyeM >= 5 && eyeM <= 120) { eyeCareInterval = (uint32_t)eyeM * 60000UL; changed = true; }
  int h2oM = doc["waterIntervalMin"] | (doc["waterInterval"] | 0);
  if (h2oM >= 10 && h2oM <= 240) { hydrationInterval = (uint32_t)h2oM * 60000UL; changed = true; }
  if (doc["buzzerEnabled"].is<bool>()) { buzzerEnabled = doc["buzzerEnabled"].as<bool>(); changed = true; }
  else if (doc["buzzer"].is<bool>())   { buzzerEnabled = doc["buzzer"].as<bool>(); changed = true; }
  if (changed) {
    lastEyeCareTime = now;
    lastHydrationTime = now;
    markCfgDirty(now);
    statePublishPending = true;
    PLAY(SND_CFG, 1);
  }
}

void handleTasks(JsonDocument& doc, unsigned long now) {
  JsonArray arr = doc["tasks"].as<JsonArray>();
  if (arr.isNull() || arr.size() == 0) return;
  uint8_t idx = 0;
  for (JsonObject o : arr) {
    if (idx >= MAX_TASKS) break;
    copyAscii(tasks[idx].title, sizeof(tasks[0].title), o["title"] | "Task");
    copyAscii(tasks[idx].cat,   sizeof(tasks[0].cat),   o["category"] | "FOCUS");
    tasks[idx].done = o["done"] | false;
    idx++;
  }
  taskCount = idx;
  tasksSynced = true;
  markCfgDirty(now);
  PLAY(SND_CFG, 1);
}

void handleTimetable(JsonDocument& doc, unsigned long now) {
  if (doc["clear"] | false) { schedCount = 0; refreshUpcomingEvent(); markCfgDirty(now); return; }
  JsonArray arr = doc["events"].as<JsonArray>();
  if (arr.isNull() || arr.size() == 0) return;
  uint8_t idx = 0;
  for (JsonObject ev : arr) {
    if (idx >= MAX_SCHED) break;
    sched[idx].day    = (int8_t)(ev["day"] | -1);
    sched[idx].hour   = (uint8_t)constrain((int)(ev["hour"] | 9), 0, 23);
    sched[idx].minute = (uint8_t)constrain((int)(ev["minute"] | 0), 0, 59);
    copyAscii(sched[idx].title, sizeof(sched[0].title), ev["title"] | "Event");
    idx++;
  }
  schedCount = idx;
  refreshUpcomingEvent();
  markCfgDirty(now);
  PLAY(SND_CFG, 1);
}

void handleCommand(JsonDocument& doc, unsigned long now) {
  const char* c = doc["cmd"] | (doc["action"] | "");
  if (!strcmp(c, "water_reminder")) {
    if (overlay == OV_NONE) lastHydrationTime = now - hydrationInterval;
  } else if (!strcmp(c, "reboot")) {
    rebootPending = true; rebootAt = now + 400UL;
  } else if (!strcmp(c, "contrast_high")) {
    contrastHigh = true; markCfgDirty(now); applyContrast();
  } else if (!strcmp(c, "contrast_low")) {
    contrastHigh = false; markCfgDirty(now); applyContrast();
  } else if (!strcmp(c, "state")) {
    publishState(true);
  } else if (!strcmp(c, "bat_full")) {
    swRemMah = SW_BAT_USABLE_MAH; lastSwBatMs = now; batteryPct = 100; publishState(true);
  } else if (!strcmp(c, "ota")) {
    openOtaWindow(now);
  } else if (!strcmp(c, "test_slouch") || !strcmp(c, "slouch")) {
    setPosture(PS_SLOUCH, now);
  } else if (!strcmp(c, "test_drowsy") || !strcmp(c, "drowsy") || !strcmp(c, "sleep")) {
    setPosture(PS_DROWSY, now);
  } else if (!strcmp(c, "test_phone") || !strcmp(c, "phone")) {
    setPosture(PS_PHONE, now);
  } else if (!strcmp(c, "test_good") || !strcmp(c, "good")) {
    setPosture(PS_GOOD, now);
  }
}

void handleOtaTrigger(JsonDocument& doc, unsigned long now) {
  const char* reqId = doc["requestId"] | "";
  const char* url = doc["url"] | "";
  long ts = doc["ts"] | 0L;

  if (!reqId[0] || strncmp(url, "https://", 8) != 0) {
    publishOtaStatus(reqId, "error", 0, "invalid_request");
    return;
  }
  if (timeSynced && ts > 0) {
    long nowEpoch = (long)time(nullptr);
    if (abs(nowEpoch - ts) > 120L) {
      publishOtaStatus(reqId, "error", 0, "stale_request");
      return;
    }
  }
  if (!isOtaPowerSafe()) {
    publishOtaStatus(reqId, "error", 0, "usb_or_battery_gate");
    return;
  }
  if (ESP.getFlashChipRealSize() < 4194304UL || ESP.getFreeSketchSpace() < 327680UL) {
    publishOtaStatus(reqId, "error", 0, "insufficient_flash");
    return;
  }

  // Note: Standard ESP8266 eboot verifies MD5 before swapping flash banks, but does NOT
  // provide automatic post-boot rollback if user application code hangs after reboot.
  otaState = OTA_STATE_UPDATING;
  otaProgressPct = 0;
  publishOtaStatus(reqId, "downloading", 0);
  publishState(true);
  audioStop();

  BearSSL::WiFiClientSecure httpsClient;
  httpsClient.setTrustAnchors(&rootCA);
  httpsClient.setBufferSizes(1024, 512);
#ifdef OTA_SIGNING_PUBKEY
  // When OTA_SIGNING_PUBKEY (RSA-2048/SHA-256) is defined in secrets.h, install signature verifier:
  // static BearSSL::PublicKey otaPubKey(OTA_SIGNING_PUBKEY);
  // static BearSSL::HashSHA256 otaHash;
  // static BearSSL::SigningVerifier otaSign(&otaPubKey);
  // Update.installSignature(&otaHash, &otaSign);
#endif

  unsigned long lastOledUpdate = 0;
  ESPhttpUpdate.rebootOnUpdate(false);
  ESPhttpUpdate.onProgress([&](int cur, int total) {
    ESP.wdtFeed();
    unsigned long m = millis();
    if (m - lastOledUpdate < 120UL && cur < total) return; // 5-10 Hz OLED progress
    lastOledUpdate = m;
    otaProgressPct = (total > 0) ? (int)((unsigned long)cur * 100UL / (unsigned long)total) : 0;
    display.clearDisplay();
    drawHeader(F("OTA FIRMWARE UPDATE"));
    display.setTextSize(1); display.setTextColor(WHITE);
    display.setCursor(6, 18); display.print(F("HTTPS Pull..."));
    display.setCursor(6, 28); display.print(F("Preserving LittleFS"));
    display.drawRect(14, 40, 100, 9, WHITE);
    int barW = (otaProgressPct * 96) / 100;
    if (barW > 0) display.fillRect(16, 42, barW, 5, WHITE);
    display.setCursor(48, 53); display.printf("%d%%", otaProgressPct);
    display.display();
  });

  t_httpUpdate_return ret = ESPhttpUpdate.update(httpsClient, url);
  if (ret == HTTP_UPDATE_OK) {
    otaState = OTA_STATE_SUCCESS;
    otaProgressPct = 100;
    publishOtaStatus(reqId, "rebooting", 100);
    publishState(true);
    delay(300);
    ESP.restart();
  } else {
    otaState = OTA_STATE_ERROR;
    publishOtaStatus(reqId, "error", otaProgressPct, ESPhttpUpdate.getLastErrorString().c_str());
    publishState(true);
    otaErrorDisplayUntil = millis() + 4000UL;
  }
}

void messageReceived(char* topic, byte* payload, unsigned int length) {
  JsonDocument doc;
  if (deserializeJson(doc, payload, length)) return;
  unsigned long now = millis();

  if      (!strcmp(topic, T_POSTURE))     handlePosture(doc, now);
  else if (!strcmp(topic, T_NOTIF))       handleNotification(doc, now);
  else if (!strcmp(topic, T_DND))         { if (doc["dnd"].is<bool>()) setDND(doc["dnd"].as<bool>(), now); }
  else if (!strcmp(topic, T_INTERVALS))   handleIntervals(doc, now);
  else if (!strcmp(topic, T_TASKS))       handleTasks(doc, now);
  else if (!strcmp(topic, T_TIMETABLE))   handleTimetable(doc, now);
  else if (!strcmp(topic, T_CMD))         handleCommand(doc, now);
  else if (!strcmp(topic, T_OTA_TRIGGER)) handleOtaTrigger(doc, now);
}

void pollLanUdp(unsigned long now) {
  if (!udpStarted) return;
  int size = lanUdp.parsePacket();
  if (size <= 0) return;
  char buf[256];
  int len = lanUdp.read(buf, sizeof(buf) - 1);
  if (len <= 0) return;
  buf[len] = 0;
  JsonDocument doc;
  if (deserializeJson(doc, buf)) return;
  lastLanUdpRx = now;
  handlePosture(doc, now);
}

// ==========================================
// --- SCHEDULE & NETWORK SERVICES ---
// ==========================================
void refreshUpcomingEvent() {
  if (schedCount == 0) {
    strcpy(nextEvTitle, "No synced events"); strcpy(nextEvClock, "PHONE"); nextEvInMin = -1;
    return;
  }
  int nowMin = 0, wd = 0;
  if (timeSynced) {
    time_t t = time(nullptr);
    struct tm* tmv = localtime(&t);
    nowMin = tmv->tm_hour * 60 + tmv->tm_min;
    wd = tmv->tm_wday;
  }
  int best = 0;
  long bestDiff = 100000000L;
  for (uint8_t i = 0; i < schedCount; i++) {
    long evMin = (long)sched[i].hour * 60 + sched[i].minute;
    long diff;
    if (!timeSynced)           diff = evMin;
    else if (sched[i].day < 0) { diff = evMin - nowMin; if (diff < 0) diff += 1440L; }
    else {
      int dd = (sched[i].day - wd + 7) % 7;
      diff = (long)dd * 1440L + evMin - nowMin;
      if (diff < 0) diff += 7L * 1440L;
    }
    if (diff < bestDiff) { bestDiff = diff; best = i; }
  }
  copyAscii(nextEvTitle, sizeof(nextEvTitle), sched[best].title);
  snprintf(nextEvClock, sizeof(nextEvClock), "%02d:%02d", sched[best].hour, sched[best].minute);
  nextEvInMin = timeSynced ? bestDiff : -1;
}

void openOtaWindow(unsigned long now) {
  if (!otaBegun && WiFi.status() == WL_CONNECTED) {
    ArduinoOTA.setHostname("deskbot");
    if (strlen(OTA_PASSWORD) > 0) ArduinoOTA.setPassword(OTA_PASSWORD);

    ArduinoOTA.onStart([]() {
      int cmd = ArduinoOTA.getCommand();
      if (cmd == U_FLASH) {
        LOGF("[OTA] Starting sketch flash update. Preserving LittleFS partitions.\n");
      } else {
        LOGF("[OTA] Filesystem update. Safely unmounting LittleFS.\n");
        LittleFS.end();
      }
      otaState = OTA_STATE_UPDATING;
      otaProgressPct = 0;
      audioStop(); // Silence audio PWM interrupts to eliminate SPI bus & flash write jitter

      display.clearDisplay();
      drawHeader(F("OTA FIRMWARE UPDATE"));
      display.setTextSize(1); display.setTextColor(WHITE);
      display.setCursor(6, 18); display.print(F("Receiving Binary..."));
      display.setCursor(6, 28); display.print(F("Preserving LittleFS"));
      display.drawRect(14, 40, 100, 9, WHITE);
      display.display();
    });

    ArduinoOTA.onProgress([](unsigned int p, unsigned int t) {
      ESP.wdtFeed(); // Feed software watchdog during large chunk transfers
      otaBytesReceived = p;
      otaBytesTotal = t;
      otaProgressPct = (t > 0) ? (int)((unsigned long)p * 100UL / t) : 0;
      int barW = (otaProgressPct * 96) / 100;
      display.fillRect(16, 42, 96, 5, BLACK);
      if (barW > 0) display.fillRect(16, 42, barW, 5, WHITE);
      display.fillRect(36, 52, 56, 10, BLACK);
      display.setCursor(44, 53);
      display.setTextSize(1); display.setTextColor(WHITE);
      display.printf("%d%%", otaProgressPct);
      display.display();
    });

    ArduinoOTA.onEnd([]() {
      otaState = OTA_STATE_SUCCESS;
      display.clearDisplay();
      drawHeader(F("OTA COMPLETE"));
      display.setTextSize(1); display.setTextColor(WHITE);
      display.setCursor(10, 18); display.print(F("MD5 VERIFIED OK"));
      display.setCursor(10, 30); display.print(F("Tasks/Schedule Kept"));
      display.setCursor(10, 44); display.print(F("Rebooting NodeMCU..."));
      display.display();
      LOGF("[OTA] Firmware successfully updated and verified by Updater.\n");
    });

    ArduinoOTA.onError([](ota_error_t e) {
      otaState = OTA_STATE_ERROR;
      const char* errStr = "UNKNOWN";
      if (e == OTA_AUTH_ERROR) errStr = "AUTH FAILED";
      else if (e == OTA_BEGIN_ERROR) errStr = "BEGIN FAILED";
      else if (e == OTA_CONNECT_ERROR) errStr = "CONNECT FAILED";
      else if (e == OTA_RECEIVE_ERROR) errStr = "RX TIMEOUT";
      else if (e == OTA_END_ERROR) errStr = "MD5/END FAILED";
      LOGF("[OTA] Error [%u]: %s. Rollback guaranteed: existing firmware v%s preserved.\n", (unsigned)e, errStr, FW_VERSION);

      display.clearDisplay();
      drawHeader(F("OTA FAILED"));
      display.setTextSize(1); display.setTextColor(WHITE);
      display.setCursor(6, 18); display.printf("ERR: %s", errStr);
      display.setCursor(6, 30); display.printf("FW v%s Kept Safe", FW_VERSION);
      display.setCursor(6, 44); display.print(F("LittleFS Unmodified"));
      display.display();
      otaErrorDisplayUntil = millis() + 4000UL;
    });

    ArduinoOTA.begin();
    otaBegun = true;
  }
  otaState = OTA_STATE_WINDOW_OPEN;
  otaUntil = now + OTA_WINDOW_MS;
  LOGF("[OTA] Window open for 10 minutes until %lu ms\n", otaUntil);
  publishState(true);
}

void onWifiUp(unsigned long now) {
  refreshIpString();
  if (lanUdp.begin(LAN_UDP_PORT)) udpStarted = true;
  // Do NOT auto-open passwordless ArduinoOTA on every Wi-Fi connect; use T_CMD {"cmd":"ota"} for LAN maintenance.
  wifiBackoffMs = 15000UL;
  mqttRetryAt = now;
}

void onWifiDown() {
  if (udpStarted) { lanUdp.stop(); udpStarted = false; }
  strcpy(deviceIP, "OFFLINE");
}

bool canBlockUi() { return overlay == OV_NONE && mode != MODE_TIMER_SET; }

void serviceWifi(unsigned long now) {
  if (WiFi.status() == WL_CONNECTED) {
    if (!wifiWasUp) { wifiWasUp = true; onWifiUp(now); }
    return;
  }
  if (wifiWasUp) { wifiWasUp = false; onWifiDown(); }
  // Non-blocking reconnect attempt without stalling UI loop
  if (due(now, wifiRetryAt)) {
    wifiMulti.run(500);
    wifiRetryAt = millis() + wifiBackoffMs;
    wifiBackoffMs = (wifiBackoffMs * 2UL > 120000UL) ? 120000UL : wifiBackoffMs * 2UL;
  }
}

void serviceTime() {
  if (timeSynced || WiFi.status() != WL_CONNECTED) return;
  if (!sntpStarted) { configTime(TZ_OFFSET_SEC, 0, "pool.ntp.org", "time.nist.gov"); sntpStarted = true; }
  if (time(nullptr) > 1700000000L) { timeSynced = true; refreshUpcomingEvent(); }
}

void attemptAWSConnect(unsigned long now) {
  if (client.connected() || WiFi.status() != WL_CONNECTED || !timeSynced) return;
  if (!tlsPrepared) {
    net.setTrustAnchors(&rootCA);
    net.setClientRSACert(&cert, &key);
    net.setBufferSizes(1024, 512);
#if USE_MFL_PROBE
    if (net.probeMaxFragmentLength(AWS_ENDPOINT, AWS_PORT, 1024)) net.setBufferSizes(1024, 512);
#endif
    tlsPrepared = true;
  }
  char cid[32];
  snprintf(cid, sizeof(cid), "DeskBot_ESP8266_%06X", (unsigned)ESP.getChipId());
  if (client.connect(cid)) {
    client.subscribe(T_POSTURE);
    client.subscribe(T_NOTIF);
    client.subscribe(T_DND);
    client.subscribe(T_INTERVALS);
    client.subscribe(T_TASKS);
    client.subscribe(T_TIMETABLE);
    client.subscribe(T_CMD);
    client.subscribe(T_OTA_TRIGGER);
    mqttBackoffMs = 12000UL;
    statePublishPending = true;
    mqttWasUp = true;
    PLAY(SND_LINK, 2);
  } else {
    mqttRetryAt = millis() + mqttBackoffMs;
    mqttBackoffMs = (mqttBackoffMs * 2UL > 120000UL) ? 120000UL : mqttBackoffMs * 2UL;
  }
}

void serviceMqtt(unsigned long now) {
  if (client.connected()) {
    client.loop();
    flushEvents();
    if (statePublishPending || due(now, nextStatePublish)) {
      publishState();
      statePublishPending = false;
      nextStatePublish = now + STATE_PUBLISH_MS;
    }
    return;
  }
  if (mqttWasUp) { mqttWasUp = false; mqttRetryAt = now + 5000UL; }
  if (due(now, mqttRetryAt) && canBlockUi()) attemptAWSConnect(now);
}

// ==========================================
// --- TOUCH, OVERLAYS & LOGIC ---
// ==========================================
void pollTouch(TouchEv& ev, unsigned long now) {
  ev.down = false; ev.longPress = false; ev.taps = 0;
  bool raw = digitalRead(TOUCH_PIN) == HIGH;
  if (raw != touchRaw) { touchRaw = raw; touchRawChange = now; }
  if ((now - touchRawChange) >= TOUCH_DEBOUNCE_MS && raw != touchPressed) {
    touchPressed = raw;
    if (touchPressed) {
      touchPressStart = now;
      touchLongFired = false;
      if (!displayOn) { touchSwallow = true; wakeDisplay(now); }
      else { ev.down = true; lastActivityMs = now; dimmed = false; }
    } else {
      if (touchSwallow) touchSwallow = false;
      else if (!touchLongFired) { tapAccum++; touchLastRelease = now; }
    }
  }
  if (touchPressed && !touchLongFired && !touchSwallow && (now - touchPressStart) >= LONG_PRESS_MS) {
    touchLongFired = true; ev.longPress = true; tapAccum = 0;
  }
  if (!touchPressed && tapAccum > 0 && (now - touchLastRelease) > MULTI_TAP_MS) {
    ev.taps = tapAccum; tapAccum = 0;
  }
}

void startNotifOverlay(unsigned long now) {
  if (!popNotif(curNotif)) return;
  clearOverride();
  overlay = OV_NOTIF; overlayStart = now; overlayDur = NOTIF_SHOW_MS;
  wakeDisplay(now);
  PLAY(SND_NOTIF, 3);
}

void startWaterOverlay(unsigned long now) {
  clearOverride();
  overlay = OV_WATER; overlayStart = now; overlayDur = WATER_TIMEOUT_MS;
  nextWaterChime = now + 15000UL;
  wakeDisplay(now);
  queueEvent(EV_WATER_REMINDER);
  PLAY(SND_HYDRATE, 4);
}

void endOverlay() {
  overlay = OV_NONE;
  display.invertDisplay(false);
  applyContrast();
}

void startEyeBreak(unsigned long now) {
  clearOverride();
  mode = MODE_EYE; modeStart = now; lastEyeCareTime = now;
  wakeDisplay(now);
  PLAY(SND_EYE_START, 3);
}

void endEyeBreak(unsigned long now, bool skipped) {
  mode = MODE_HOME; lastEyeCareTime = now;
  if (skipped) PLAY(SND_TICK, 1); else PLAY(SND_EYE_DONE, 3);
}

void handleOverlayInput(const TouchEv& ev, unsigned long now) {
  if (overlay == OV_NOTIF) {
    if (ev.down) { if (nqCount > 0) startNotifOverlay(now); else endOverlay(); PLAY(SND_TICK, 1); }
  } else if (overlay == OV_WATER) {
    if (ev.down) {
      queueEvent(EV_WATER_ACK);
      hydrationMisses = 0;
      lastHydrationTime = now;
      overlay = OV_WATER_OK; overlayStart = now; overlayDur = WATER_OK_MS;
      PLAY(SND_WATER_OK, 4);
    }
  }
}

void updateOverlays(unsigned long now) {
  if (overlay == OV_NOTIF) {
    if (now - overlayStart >= overlayDur) { if (nqCount > 0) startNotifOverlay(now); else endOverlay(); }
  } else if (overlay == OV_WATER) {
    if (now - overlayStart >= overlayDur) {
      queueEvent(EV_WATER_MISSED);
      hydrationMisses++;
      if (hydrationMisses == 1 && hydrationInterval > WATER_RETRY_MS) lastHydrationTime = now - (hydrationInterval - WATER_RETRY_MS);
      else lastHydrationTime = now;
      endOverlay();
    } else if (due(now, nextWaterChime)) {
      PLAY(SND_HYDRATE_NAG, 3);
      nextWaterChime += 15000UL;
    }
  } else if (overlay == OV_WATER_OK) {
    if (now - overlayStart >= overlayDur) endOverlay();
  } else if (nqCount > 0) {
    startNotifOverlay(now);
  }
}

void handleHomeInput(const TouchEv& ev, unsigned long now) {
  if (mode == MODE_EYE) { if (ev.down) endEyeBreak(now, true); return; }

  if (mode == MODE_TIMER_RUN) {
    if (ev.longPress) { mode = MODE_HOME; timerDuration = 0; PLAY(SND_CONFIRM, 2); }
    return;
  }

  if (mode == MODE_TIMER_SET) {
    if (ev.longPress) { mode = MODE_TIMER_RUN; timerStart = now; PLAY(SND_TIMER_START, 2); }
    else if (ev.taps == 1) { timerDuration += 5UL * 60000UL; if (timerDuration > 60UL * 60000UL) timerDuration = 5UL * 60000UL; PLAY(SND_TICK, 1); }
    else if (ev.taps >= 2) { timerDuration = (timerDuration > 5UL * 60000UL) ? timerDuration - 5UL * 60000UL : 60UL * 60000UL; PLAY(SND_TICK, 1); }
    return;
  }

  if (ev.longPress) {
    if (uiMode == 5) { setDND(!isDND, now); if (isDND) PLAY(SND_DND_ON, 2); }
    else { mode = MODE_TIMER_SET; timerDuration = 5UL * 60000UL; uiMode = 0; PLAY(SND_CONFIRM, 2); }
    return;
  }
  if (ev.taps == 1) {
    uiMode = (uiMode + 1) % 6; lastMenuTouch = now; PLAY(SND_TICK, 1);
  } else if (ev.taps == 2) {
    uiMode = 0; isOverridden = true; overrideType = 1; overrideEnd = now + 3000UL; PLAY(SND_SHY, 2);
  } else if (ev.taps == 3) {
    uiMode = 0; isOverridden = true; overrideType = 2; overrideEnd = now + 1500UL; PLAY(SND_GLITCH, 2);
  } else if (ev.taps >= 4) {
    uiMode = 0; isOverridden = true; overrideType = 3; overrideEnd = now + 2500UL; PLAY(SND_DIZZY, 2);
  }
}

void updateLogic(unsigned long now) {
  bool fresh = (lastPostureRx != 0) && ((now - lastPostureRx) < FEED_TIMEOUT_MS);
  if (feedFresh && !fresh) { feedFresh = false; statePublishPending = true; }

  updateOverlays(now);

  if (overlay == OV_NONE) {
    if (isOverridden && due(now, overrideEnd)) clearOverride();
    if (uiMode != 0 && mode == MODE_HOME && !isPenalty(postureState) && (now - lastMenuTouch) > MENU_IDLE_MS) uiMode = 0;

    if (mode == MODE_TIMER_RUN && (now - timerStart) >= timerDuration) {
      mode = MODE_HOME; timerDuration = 0; wakeDisplay(now); PLAY(SND_TIMER_DONE, 4);
    }
    if (mode == MODE_EYE && (now - modeStart) >= EYE_BREAK_MS) endEyeBreak(now, false);

    if (mode == MODE_HOME && postureState != PS_AWAY) {
      if ((now - lastHydrationTime) >= hydrationInterval) startWaterOverlay(now);
      else if ((now - lastEyeCareTime) >= eyeCareInterval) startEyeBreak(now);
    }

    if (isPenalty(postureState) && mode == MODE_HOME && nagCount < nagMax(postureState) && due(now, nextNagAt)) {
      playPenalty(postureState);
      nagCount++;
      nextNagAt = now + nagInterval(postureState);
    }
  }

#if AUTO_DIM
  bool wantDim = (overlay == OV_NONE) && !isPenalty(postureState) && ((now - lastActivityMs) > DIM_AFTER_MS);
  if (wantDim != dimmed) { dimmed = wantDim; applyContrast(); }
#endif
  if (rebootPending && due(now, rebootAt)) ESP.restart();
}

// ==========================================
// --- OLED RENDERING ---
// ==========================================
void drawBatteryBadge(int x, int y) {
  display.drawRect(x, y, 13, 7, WHITE);
  display.fillRect(x + 13, y + 2, 2, 3, WHITE);
  if (batteryPct >= 0) {
    int w = (constrain(batteryPct, 0, 100) * 9) / 100;
    if (w > 0) display.fillRect(x + 2, y + 2, w, 3, WHITE);
  }
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(x + 18, y);
  if (batteryPct >= 0) { display.print(batteryPct); display.print('%'); }
  else display.print(F("--"));
}

void drawHeader(const __FlashStringHelper* title) {
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(4, 1); display.print(title);
  drawBatteryBadge(84, 1);
  display.drawFastHLine(0, 10, 128, WHITE);
}

void drawPageDots(int count, int active) {
  for (int i = 0; i < count; i++) {
    if (i == active) display.fillCircle(110 + i * 6, 59, 2, WHITE);
    else display.drawCircle(110 + i * 6, 59, 2, WHITE);
  }
}

void drawFluidFace(unsigned long now) {
  if (now - lastLookChange > nextLookDelay) {
    tgtLookX = (float)random(-13, 14); tgtLookY = (float)random(-4, 5);
    lastLookChange = now; nextLookDelay = (unsigned long)random(2800, 5500);
  }
  if (blinkPhase == 0 && (now - lastBlink) > 3800UL) { blinkPhase = 1; doubleBlink = (random(0, 4) == 0); }
  if (blinkPhase == 1)      { tgtSquish = 38; if (squish >= 34) blinkPhase = 2; }
  else if (blinkPhase == 2) {
    tgtSquish = 0;
    if (squish <= 2) { if (doubleBlink) { doubleBlink = false; blinkPhase = 1; } else { blinkPhase = 0; lastBlink = now; } }
  } else tgtSquish = 0;

  lookX += (tgtLookX - lookX) * 0.18f;
  lookY += (tgtLookY - lookY) * 0.18f;
  squish += (tgtSquish - squish) * 0.45f;

  float breathe = sinf(now / 450.0f) * 1.8f;
  int h = (int)(40 + breathe - squish);
  if (h < 4) h = 4;
  int r = (h < 12) ? 2 : 10;
  int y = 12 + (40 - h) / 2 + (int)lookY;
  display.fillRoundRect(27 + (int)lookX, y, 27, h, r, WHITE);
  display.fillRoundRect(74 + (int)lookX, y, 27, h, r, WHITE);
}

void drawAngryFace(unsigned long now) {
  int jx = (int)(sinf(now / 65.0f) * 2);
  int slam = (int)(fabsf(sinf(now / 380.0f)) * 4);

  display.fillRoundRect(28 + jx, 17 + slam, 22, 28, 5, WHITE);
  display.fillTriangle(25 + jx, 11 + slam, 53 + jx, 11 + slam, 53 + jx, 27 + slam, BLACK);
  display.drawLine(27 + jx, 12 + slam, 52 + jx, 27 + slam, WHITE);
  display.drawLine(27 + jx, 13 + slam, 52 + jx, 28 + slam, WHITE);

  display.fillRoundRect(78 + jx, 17 + slam, 22, 28, 5, WHITE);
  display.fillTriangle(103 + jx, 11 + slam, 75 + jx, 11 + slam, 75 + jx, 27 + slam, BLACK);
  display.drawLine(101 + jx, 12 + slam, 76 + jx, 27 + slam, WHITE);
  display.drawLine(101 + jx, 13 + slam, 76 + jx, 28 + slam, WHITE);

  display.drawLine(61, 8 + slam, 64, 13 + slam, WHITE);
  display.drawLine(67, 8 + slam, 64, 13 + slam, WHITE);
  int p = (int)((now / 90UL) % 14);
  display.drawCircle(8, 50 - p, 1 + (p / 6), WHITE);
  display.drawCircle(120, 46 - ((p + 7) % 14), 1 + (((p + 7) % 14) / 6), WHITE);
}

void drawPhoneFace(unsigned long now) {
  int sx = (int)(sinf(now / 420.0f) * 8);
  int lift = (int)(fabsf(sinf(now / 520.0f)) * 4);

  display.fillRoundRect(27 + sx, 29, 25, 7, 3, WHITE);
  display.drawLine(25 + sx, 26, 54 + sx, 27, WHITE);

  display.fillRoundRect(75 + sx, 17 - lift, 25, 22, 6, WHITE);
  display.drawLine(75 + sx, 13 - lift, 100 + sx, 15 - lift, WHITE);

  if ((now / 350UL) % 2 == 0) {
    display.drawRoundRect(114, 4, 9, 15, 2, WHITE);
    display.drawFastHLine(117, 16, 3, WHITE);
  }
}

void drawDrowsyFace(unsigned long now) {
  float t = (float)(now % 5000UL) / 5000.0f;
  int lid = (t < 0.8f) ? (int)(5 + (t / 0.8f) * 21) : (int)(26 - ((t - 0.8f) / 0.2f) * 21);
  int nod = (int)(sinf(now / 1100.0f) * 3);

  display.fillRoundRect(25, 14 + nod, 28, 30, 8, WHITE);
  display.fillRect(24, 13 + nod, 30, lid, BLACK);
  display.drawFastHLine(25, 14 + nod + lid, 28, WHITE);
  display.fillRoundRect(75, 14 + nod, 28, 30, 8, WHITE);
  display.fillRect(74, 13 + nod, 30, lid, BLACK);
  display.drawFastHLine(75, 14 + nod + lid, 28, WHITE);

  int d = (int)((now / 130UL) % 18);
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(108, 26 - d); display.print('z');
  display.setCursor(116, 18 - ((d + 9) % 18)); display.print('Z');
}

void drawAwayFace(unsigned long now) {
  int by = (int)(sinf(now / 850.0f) * 2);
  for (int k = 0; k < 2; k++) {
    int ox = k ? 50 : 0;
    display.drawLine(28 + ox, 32 + by, 38 + ox, 36 + by, WHITE);
    display.drawLine(38 + ox, 36 + by, 50 + ox, 32 + by, WHITE);
    display.drawLine(28 + ox, 33 + by, 38 + ox, 37 + by, WHITE);
    display.drawLine(38 + ox, 37 + by, 50 + ox, 33 + by, WHITE);
  }
  display.fillCircle(10, 10, 5, WHITE);
  display.fillCircle(13, 9, 5, BLACK);
  int d = (int)((now / 160UL) % 16);
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(102, 24 - d); display.print('z');
  display.setCursor(111, 17 - ((d + 8) % 16)); display.print('Z');
}

void drawShyFace() {
  display.fillRoundRect(30, 22, 22, 18, 6, WHITE);
  display.fillRoundRect(76, 22, 22, 18, 6, WHITE);
  display.drawLine(24, 44, 32, 42, WHITE); display.drawLine(28, 46, 36, 44, WHITE);
  display.drawLine(92, 42, 100, 44, WHITE); display.drawLine(96, 44, 104, 46, WHITE);
}

void drawGlitchFace(unsigned long now) {
  for (int i = 0; i < 6; i++) display.fillRect(random(0, 128), random(0, 64), random(10, 50), random(2, 8), WHITE);
  display.invertDisplay(((now / 50UL) % 2) == 0);
}

void drawDizzyFace(unsigned long now) {
  int s = (int)(sinf(now / 100.0f) * 4);
  display.drawCircle(40 + s, 32 - s, 12, WHITE); display.drawCircle(40 - s, 32 + s, 6, WHITE); display.fillCircle(40, 32, 2, WHITE);
  display.drawCircle(88 - s, 32 + s, 12, WHITE); display.drawCircle(88 + s, 32 - s, 6, WHITE); display.fillCircle(88, 32, 2, WHITE);
  display.drawLine(56, 48 + s, 72, 48 - s, WHITE);
}

void drawHomeFace(unsigned long now) {
  if (isOverridden) {
    if (overrideType == 1) drawShyFace();
    else if (overrideType == 2) drawGlitchFace(now);
    else drawDizzyFace(now);
    return;
  }
  switch (postureState) {
    case PS_SLOUCH: drawAngryFace(now);  break;
    case PS_PHONE:  drawPhoneFace(now);  break;
    case PS_DROWSY: drawDrowsyFace(now); break;
    case PS_AWAY:   drawAwayFace(now);   break;
    default:        drawFluidFace(now);  break;
  }
}

void drawTimePage() {
  drawHeader(F("LOCAL TIME"));
  display.setTextColor(WHITE);
  if (!timeSynced) { display.setTextSize(1); display.setCursor(20, 30); display.print(F("Offline / No NTP")); return; }
  time_t t = time(nullptr);
  struct tm* tmv = localtime(&t);
  int h12 = tmv->tm_hour % 12; if (h12 == 0) h12 = 12;
  char hh[4], mm[4];
  snprintf(hh, sizeof(hh), "%02d", h12);
  snprintf(mm, sizeof(mm), "%02d", tmv->tm_min);
  display.setTextSize(3);
  display.setCursor(12, 16); display.print(hh);
  if (tmv->tm_sec % 2 == 0) { display.setCursor(48, 16); display.print(':'); }
  display.setCursor(66, 16); display.print(mm);
  display.setTextSize(1);
  display.setCursor(106, 17); display.print(tmv->tm_hour >= 12 ? F("PM") : F("AM"));
  char ds[24];
  snprintf(ds, sizeof(ds), "%s %02d %s %04d", DAY3[tmv->tm_wday % 7], tmv->tm_mday, MON3[tmv->tm_mon % 12], tmv->tm_year + 1900);
  display.setCursor((128 - (int)strlen(ds) * 6) / 2, 48);
  display.print(ds);
}

void drawTasksPage(unsigned long now) {
  drawHeader(tasksSynced ? F("TASKS") : F("TASKS (SAVED)"));
  display.setTextSize(1); display.setTextColor(WHITE);
  if (taskCount == 0) { display.setCursor(12, 30); display.print(F("No tasks available")); return; }
  const uint8_t perPage = 4;
  uint8_t pages = (taskCount + perPage - 1) / perPage;
  uint8_t page = (pages > 1) ? (uint8_t)((now / 4000UL) % pages) : 0;
  for (uint8_t r = 0; r < perPage; r++) {
    uint8_t idx = page * perPage + r;
    if (idx >= taskCount) break;
    int y = 14 + r * 11;
    display.drawRect(2, y, 7, 7, WHITE);
    if (tasks[idx].done) display.fillRect(4, y + 2, 3, 3, WHITE);
    char tt[16]; snprintf(tt, sizeof(tt), "%.15s", tasks[idx].title);
    display.setCursor(13, y); display.print(tt);
    if (tasks[idx].done) display.drawFastHLine(13, y + 3, (int)strlen(tt) * 6, WHITE);
    char cc[4]; snprintf(cc, sizeof(cc), "%.3s", tasks[idx].cat);
    display.setCursor(108, y); display.print(cc);
  }
  if (pages > 1) drawPageDots(pages, page);
}

void drawTimetablePage() {
  drawHeader(F("TIMETABLE"));
  display.setTextColor(WHITE); display.setTextSize(1);
  display.drawRoundRect(2, 14, 124, 47, 3, WHITE);
  char t[20]; snprintf(t, sizeof(t), "%.19s", nextEvTitle);
  display.setCursor(8, 19); display.print(t);
  display.drawFastHLine(6, 30, 116, WHITE);
  display.setTextSize(2); display.setCursor(8, 36); display.print(nextEvClock);
  display.setTextSize(1);
  if (nextEvInMin >= 0) {
    char eta[16]; formatEta(nextEvInMin, eta, sizeof(eta));
    display.setCursor(74, 40); display.print(eta);
  } else if (schedCount > 0) {
    char c[12]; snprintf(c, sizeof(c), "%u items", schedCount);
    display.setCursor(74, 40); display.print(c);
  }
}

void drawDndPage(unsigned long now) {
  drawHeader(isDND ? F("MODE: DND") : F("MODE: OPEN"));
  display.setTextColor(WHITE);
  display.drawRoundRect(4, 14, 120, 46, 3, WHITE);
  display.setTextSize(2);
  if (isDND) {
    display.setCursor(40, 20); display.print(F("BUSY"));
    if ((now / 500UL) % 2 == 0) display.fillCircle(24, 26, 5, WHITE); else display.drawCircle(24, 26, 5, WHITE);
    display.setTextSize(1);
    display.setCursor(14, 40); display.print(F("Chimes muted"));
  } else {
    display.setCursor(14, 20); display.print(F("AVAILABLE"));
    display.setTextSize(1);
    display.setCursor(14, 40); display.print(F("Alerts & chimes on"));
  }
  display.setTextSize(1);
  display.setCursor(22, 51); display.print(F("hold: toggle"));
}

void drawDiagPage(unsigned long now) {
  drawHeader(F("DIAGNOSTICS"));
  display.setTextSize(1); display.setTextColor(WHITE);
  int page = (int)((now / 4000UL) % 3);
  char b[32];
  bool wifiOk = WiFi.status() == WL_CONNECTED;
  if (page == 0) {
    if (wifiOk) snprintf(b, sizeof(b), "Wi-Fi %ddBm", (int)WiFi.RSSI()); else snprintf(b, sizeof(b), "Wi-Fi OFFLINE");
    display.setCursor(2, 14); display.print(b);
    snprintf(b, sizeof(b), "IP %s", deviceIP);
    display.setCursor(2, 24); display.print(b);
    bool udpOk = lastLanUdpRx != 0 && (now - lastLanUdpRx) < 10000UL;
    const char* net_s = client.connected() ? (udpOk ? "AWS + UDP" : "AWS MQTT") : (udpOk ? "LAN UDP" : "STANDALONE");
    snprintf(b, sizeof(b), "Net %s", net_s);
    display.setCursor(2, 34); display.print(b);
    display.setCursor(2, 44); display.print(timeSynced ? F("Clock synced") : F("Offline clock"));
  } else if (page == 1) {
    snprintf(b, sizeof(b), "AI %.17s", postureLabel(postureState));
    display.setCursor(2, 14); display.print(b);
    snprintf(b, sizeof(b), "Focus %d%% Strk %lum", currentFocusScore, (unsigned long)((now - lastViolationTime) / 60000UL));
    display.setCursor(2, 24); display.print(b);
    if (feedFresh) snprintf(b, sizeof(b), "Feed LIVE %lus", (unsigned long)((now - lastPostureRx) / 1000UL));
    else           snprintf(b, sizeof(b), lastPostureRx ? "Feed LOST" : "Feed none yet");
    display.setCursor(2, 34); display.print(b);
    snprintf(b, sizeof(b), "Alerts %d  DND %s", phoneStrikes, isDND ? "ON" : "OFF");
    display.setCursor(2, 44); display.print(b);
  } else {
    unsigned long upMin = now / 60000UL;
    snprintf(b, sizeof(b), "Up %luh%lum Heap %uK", upMin / 60, upMin % 60, (unsigned)(ESP.getFreeHeap() / 1024));
    display.setCursor(2, 14); display.print(b);
    snprintf(b, sizeof(b), "Eye %lum  H2O %lum", (unsigned long)(eyeCareInterval / 60000UL), (unsigned long)(hydrationInterval / 60000UL));
    display.setCursor(2, 24); display.print(b);
    if (batteryPct >= 0) snprintf(b, sizeof(b), "Bat %d%%  Bz %s", batteryPct, buzzerEnabled ? "ON" : "OFF");
    else                 snprintf(b, sizeof(b), "Bat -- (A0 n/c) Bz %s", buzzerEnabled ? "ON" : "OFF");
    display.setCursor(2, 34); display.print(b);
    snprintf(b, sizeof(b), "Rst %.17s", resetReason);
    display.setCursor(2, 44); display.print(b);
  }
  drawPageDots(3, page);
}

void drawTimerSetup() {
  drawHeader(F("SET TIMER"));
  char b[8];
  snprintf(b, sizeof(b), "%lum", (unsigned long)(timerDuration / 60000UL));
  display.setTextColor(WHITE);
  display.setTextSize(3);
  display.setCursor((128 - (int)strlen(b) * 18) / 2, 20);
  display.print(b);
  display.setTextSize(1);
  display.setCursor(7, 52); display.print(F("Tap:+5m  Hold:Start"));
}

void drawSandClock(int pct, unsigned long now) {
  pct = constrain(pct, 0, 100);
  display.fillRect(36, 1, 56, 3, WHITE);
  display.fillRect(36, 60, 56, 3, WHITE);
  display.drawLine(40, 4, 62, 30, WHITE);  display.drawLine(88, 4, 66, 30, WHITE);
  display.drawLine(40, 60, 62, 34, WHITE); display.drawLine(88, 60, 66, 34, WHITE);
  display.drawFastHLine(62, 30, 5, BLACK);

  int topH = (pct * 24) / 100;
  for (int dy = 0; dy < topH; dy++) {
    int y = 29 - dy;
    int hw = 19 - ((y - 4) * 18) / 25;
    if (hw < 1) hw = 1;
    display.drawFastHLine(64 - hw, y, hw * 2 + 1, WHITE);
  }

  int botH = ((100 - pct) * 24) / 100;
  for (int k = 0; k < botH; k++) {
    int y = 58 - k;
    int mound = 19 * (botH - k) / (botH + 1);
    int limit = 1 + ((y - 34) * 18) / 25;
    int hw = mound < limit ? mound : limit;
    if (hw < 1) hw = 1;
    display.drawFastHLine(64 - hw, y, hw * 2 + 1, WHITE);
  }

  if (pct > 0 && pct < 100) {
    int top = 58 - botH;
    if (top > 32) display.drawFastVLine(64, 31, top - 31, WHITE);
    int g = (int)((now / 30UL) % 24);
    display.drawPixel(63, 33 + g, WHITE);
    display.drawPixel(65, 33 + ((g + 11) % 24), WHITE);
  }
}

void drawEyeBreak(unsigned long now) {
  int pct = 100 - (int)(((now - modeStart) * 100UL) / EYE_BREAK_MS);
  drawSandClock(pct, now);
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(2, 22);  display.print(F("LOOK"));
  display.setCursor(2, 32);  display.print(F("AWAY"));
  display.setCursor(98, 27); display.print(F("20ft"));
}

void drawNotifOverlay(unsigned long now) {
  display.drawRoundRect(0, 0, 128, 64, 4, WHITE);
  display.fillRect(1, 1, 126, 13, WHITE);
  display.setTextSize(1); display.setTextColor(BLACK);
  display.setCursor(5, 4); display.print(curNotif.src);
  if (nqCount > 0) {
    char q[6]; snprintf(q, sizeof(q), "+%u", (unsigned)nqCount);
    display.setCursor(124 - (int)strlen(q) * 6, 4); display.print(q);
  }
  display.setTextColor(WHITE);
  display.setCursor(5, 18); display.print(curNotif.sender);
  display.drawFastHLine(4, 28, 120, WHITE);
  char l1[24], l2[24];
  wrap2(curNotif.msg, l1, l2, 20);
  display.setCursor(5, 32); display.print(l1);
  display.setCursor(5, 43); display.print(l2);
  unsigned long el = now - overlayStart; if (el > overlayDur) el = overlayDur;
  int w = (int)((118UL * (overlayDur - el)) / overlayDur);
  if (w > 0) display.fillRect(5, 58, w, 2, WHITE);
}

void drawWaterOverlay(unsigned long now) {
  display.setTextSize(1); display.setTextColor(WHITE);
  display.drawRoundRect(2, 0, 124, 14, 3, WHITE);
  display.setCursor(22, 3); display.print(F("DRINK WATER NOW"));

  const int gx = 14;
  display.drawLine(gx, 19, gx + 5, 53, WHITE);
  display.drawLine(gx + 26, 19, gx + 21, 53, WHITE);
  display.drawLine(gx + 5, 53, gx + 21, 53, WHITE);
  unsigned long el = now - overlayStart; if (el > overlayDur) el = overlayDur;
  int level = 6 + (int)((26UL * (overlayDur - el)) / overlayDur);
  int surface = 52 - level;
  for (int x = gx + 6; x <= gx + 20; x++) {
    int y0 = surface + (int)(sinf(now / 180.0f + x * 0.7f) * 2.0f);
    if (y0 < 21) y0 = 21;
    if (y0 < 52) display.drawFastVLine(x, y0, 52 - y0, WHITE);
  }
  display.setCursor(48, 21); display.print(F("HYDRATE //"));
  display.setCursor(48, 32); display.print(F("LOG REFUEL"));
  if ((now / 350UL) % 2 == 0) {
    display.fillRect(45, 44, 80, 14, WHITE);
    display.setTextColor(BLACK);
  } else {
    display.drawRect(45, 44, 80, 14, WHITE);
  }
  display.setCursor(49, 47); display.print(F("[TAP SENSOR]"));
  display.setTextColor(WHITE);
  int bar = (int)((124UL * (overlayDur - el)) / overlayDur);
  display.drawFastHLine(2, 63, bar, WHITE);
}

void drawWaterOkOverlay() {
  display.drawRoundRect(4, 4, 120, 56, 4, WHITE);
  display.fillRoundRect(8, 8, 112, 14, 2, WHITE);
  display.setTextSize(1); display.setTextColor(BLACK);
  display.setCursor(18, 11); display.print(F("HYDRATION LOGGED"));
  display.setTextColor(WHITE); display.setTextSize(2);
  display.setCursor(16, 34); display.print(F("+1 STREAK"));
}

unsigned long frameInterval() {
  if (overlay != OV_NONE) return 40UL;
  if (mode == MODE_TIMER_RUN || mode == MODE_EYE) return 70UL;
  if (mode == MODE_TIMER_SET) return 250UL;
  if (isOverridden || isPenalty(postureState)) return 40UL;
  if (uiMode == 5) return 100UL;
  if (uiMode != 0) return 200UL;
  if (postureState == PS_AWAY || dimmed) return 80UL;
  return 40UL;
}

void renderFrame(unsigned long now) {
  display.clearDisplay();
  if (overlay == OV_NOTIF)         drawNotifOverlay(now);
  else if (overlay == OV_WATER)    drawWaterOverlay(now);
  else if (overlay == OV_WATER_OK) drawWaterOkOverlay();
  else if (mode == MODE_EYE)       drawEyeBreak(now);
  else if (mode == MODE_TIMER_SET) drawTimerSetup();
  else if (mode == MODE_TIMER_RUN) {
    unsigned long el = now - timerStart; if (el > timerDuration) el = timerDuration;
    drawSandClock(100 - (int)((el * 100UL) / (timerDuration ? timerDuration : 1)), now);
  } else {
    switch (uiMode) {
      case 1:  drawTimePage();      break;
      case 2:  drawDiagPage(now);   break;
      case 3:  drawTasksPage(now);  break;
      case 4:  drawTimetablePage(); break;
      case 5:  drawDndPage(now);    break;
      default: drawHomeFace(now);   break;
    }
  }
  display.display();
}

// ==========================================
// --- BOOT, SETUP & LOOP ---
// ==========================================
void bootWait(unsigned long ms) {
  unsigned long t = millis();
  while (millis() - t < ms) { audioUpdate(); yield(); delay(1); }
}

void drawHudBrackets() {
  display.drawFastHLine(2, 2, 8, WHITE);    display.drawFastVLine(2, 2, 8, WHITE);
  display.drawFastHLine(118, 2, 8, WHITE);  display.drawFastVLine(125, 2, 8, WHITE);
  display.drawFastHLine(2, 61, 8, WHITE);   display.drawFastVLine(2, 54, 8, WHITE);
  display.drawFastHLine(118, 61, 8, WHITE); display.drawFastVLine(125, 54, 8, WHITE);
}

void drawBootStep(const __FlashStringHelper* text, int pct) {
  display.clearDisplay();
  drawHudBrackets();
  display.fillRoundRect(36, 12, 20, 12, 4, WHITE);
  display.fillRoundRect(72, 12, 20, 12, 4, WHITE);
  display.setTextSize(1); display.setTextColor(WHITE);
  display.setCursor(14, 32); display.print(text);
  display.drawRoundRect(14, 46, 100, 8, 2, WHITE);
  int w = (constrain(pct, 0, 100) * 96) / 100;
  if (w > 0) display.fillRect(16, 48, w, 4, WHITE);
  display.display();
}

void bootAnimation() {
  PLAY(SND_BOOT, 2);
  for (int h = 2; h <= 34; h += 4) {
    display.clearDisplay(); drawHudBrackets();
    int y = 32 - h / 2;
    display.fillRoundRect(28, y, 26, h, 8, WHITE);
    display.fillRoundRect(74, y, 26, h, 8, WHITE);
    display.display(); bootWait(18);
  }
  display.clearDisplay(); drawHudBrackets();
  display.setTextSize(2); display.setTextColor(WHITE);
  display.setCursor(22, 18); display.print(F("DeskBot"));
  display.setTextSize(1);
  display.setCursor(34, 40); display.print(F("OS // v" FW_VERSION));
  display.display();
  bootWait(600);
}

void setup() {
  Serial.begin(115200);
  pinMode(BUZZER_PIN, OUTPUT);
  digitalWrite(BUZZER_PIN, BUZZER_IDLE_LEVEL);
  pinMode(TOUCH_PIN, INPUT);
  pinMode(BATTERY_ADC_PIN, INPUT);

  strncpy(resetReason, ESP.getResetReason().c_str(), sizeof(resetReason) - 1);
  resetReason[sizeof(resetReason) - 1] = 0;
  LOGF("\n[BOOT] DeskBot v%s, reset: %s\n", FW_VERSION, resetReason);

  setDefaultTasks();
  loadConfig();
  updateBattery(millis());

  Wire.begin();
  Wire.setClock(400000L);
  display.begin(0x3C, true);
  display.setTextWrap(false);
  contrastNow = baseContrast();
  display.setContrast(contrastNow);

  unsigned long t0 = millis();
  for (uint8_t i = 0; i < 6; i++) lastAlarmAt[i] = t0 - ALARM_COOLDOWN_MS;

  WiFi.persistent(false);
  WiFi.mode(WIFI_STA);
  WiFi.setSleepMode(WIFI_MODEM_SLEEP);
  WiFi.setOutputPower(WIFI_TX_DBM);
  wifiMulti.addAP(WIFI_SSID_1, WIFI_PASS_1);
  wifiMulti.addAP(WIFI_SSID_2, WIFI_PASS_2);

  client.setServer(AWS_ENDPOINT, AWS_PORT);
  client.setBufferSize(1024);
  client.setKeepAlive(60);
  client.setSocketTimeout(4);
  client.setCallback(messageReceived);

  bootAnimation();

  unsigned long wifiStart = millis();
  while (wifiMulti.run() != WL_CONNECTED && (millis() - wifiStart) < 7000UL) {
    drawBootStep(F("Linking Wi-Fi..."), 10 + (int)((millis() - wifiStart) * 35UL / 7000UL));
    audioUpdate(); delay(200); yield();
  }

  unsigned long now = millis();
  if (WiFi.status() == WL_CONNECTED) {
    wifiWasUp = true;
    onWifiUp(now);
    drawBootStep(F("Syncing clock..."), 55);
    unsigned long ntpStart = millis();
    while (!timeSynced && (millis() - ntpStart) < 3500UL) { serviceTime(); audioUpdate(); delay(150); yield(); }
    drawBootStep(F("Attaching AWS IoT..."), 80);
    attemptAWSConnect(millis());
  } else {
    drawBootStep(F("Offline mode ready"), 100);
    wifiRetryAt = millis() + 20000UL;
    bootWait(250);
  }
  drawBootStep(F("System online!"), 100);
  bootWait(200);

  now = millis();
  lastEyeCareTime = lastHydrationTime = lastViolationTime = lastActivityMs = lastMenuTouch = lastBlink = now;
  nextStatePublish = now + STATE_PUBLISH_MS;
  refreshUpcomingEvent();
}

void loop() {
  unsigned long now = millis();

  serviceWifi(now);
  serviceTime();
  if (WiFi.status() == WL_CONNECTED) {
    pollLanUdp(now);
    if (otaBegun && !due(now, otaUntil)) ArduinoOTA.handle();
  }
  serviceMqtt(now);
  updateBattery(now);
  audioUpdate();

  TouchEv ev;
  pollTouch(ev, now);
  if (overlay != OV_NONE) handleOverlayInput(ev, now);
  else                    handleHomeInput(ev, now);

  updateLogic(now);
  saveConfigIfDirty(now);

  if (nextStatePublish == 0) nextStatePublish = now + STATE_PUBLISH_MS;
  if (displayOn && due(now, nextFrameAt)) {
    if (otaState != OTA_STATE_UPDATING && otaErrorDisplayUntil == 0) {
      renderFrame(now);
    } else if (otaErrorDisplayUntil != 0 && now >= otaErrorDisplayUntil) {
      otaErrorDisplayUntil = 0;
      otaState = OTA_STATE_IDLE;
      renderFrame(now);
    }
    nextFrameAt = millis() + frameInterval();
  }

  if (timeSynced && (now % 10000UL) < 50UL) refreshUpcomingEvent();
  delay(displayOn ? 3 : 12);
}

