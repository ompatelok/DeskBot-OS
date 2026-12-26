import hashlib
import logging
from logging.handlers import RotatingFileHandler
import math
import os
import random
import signal
import sys

# Suppress MediaPipe / TensorFlow C++ Clearcut and feedback warnings before importing mediapipe
os.environ["TF_CPP_MIN_LOG_LEVEL"] = "3"
os.environ["GLOG_minloglevel"] = "3"

import cv2
import glob
import mediapipe as mp
import joblib
import numpy as np
import time
import json
import queue
import socket
import sqlite3
import tempfile
import threading
import tkinter as tk
from collections import deque
from tkinter import simpledialog, messagebox
import requests
from AWSIoTPythonSDK.MQTTLib import AWSIoTMQTTClient


# ==========================================
# --- 0. DYNAMIC PATHS & CLOUD CONFIG ---
# ==========================================
BASE_DIR = os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))
DATA_DIR = os.path.join(BASE_DIR, "data") if os.path.isdir(os.path.join(BASE_DIR, "data")) else BASE_DIR
VERSIONS_DIR = os.path.join(BASE_DIR, "versions")
CERTS_DIR = os.path.join(DATA_DIR, "certs")
MODELS_DIR = os.path.join(DATA_DIR, "models")
LOGS_DIR = os.path.join(DATA_DIR, "logs")
LOG_FILE = os.path.join(LOGS_DIR, "deskbot.log")
CONFIG_FILE = os.path.join(DATA_DIR, "deskbot_config.json")
DB_PATH = os.path.join(DATA_DIR, "deskbot_local.db")
HUD_VERSION = "3.9.0"
HUD_BUILD = 390
WINDOW_TITLE = "DeskBot HUD v3.9"

CAM_W, CAM_H, SB_W = 640, 540, 220
CANVAS_W = CAM_W + SB_W
SX1, SX2 = CAM_W + 12, CANVAS_W - 12
HIT_SLOP = 3
MAX_DISPLAY_FPS = 120.0
ECO_DISPLAY_FPS = 20.0
MAX_LIVE_PAYLOAD_BYTES = 255  # Matches ESP8266 pollLanUdp char buf[256] (null-terminated)
MAX_AWS_PAYLOAD_BYTES = 120_000

DEFAULT_CONFIG = {
    "version": "3.9.0-WirelessUpdateReady",
    "device_id": "DeskBot_Unit_01",
    "ai_delays": {
        "slouch_delay": 5,
        "drowsy_delay": 3,
        "phone_delay": 10,
    },
    "network": {
        "udp_broadcast_ip": "255.255.255.255",
        "udp_port": 4210,
        "cloud_heartbeat_sec": 30.0,
        "score_delta_threshold": 5,
    },
    "aws": {
        "endpoint": "YOUR_NEW_AWS_ENDPOINT-ats.iot.us-east-1.amazonaws.com",
        "port": 8883,
    },
}

logger = logging.getLogger("deskbot.hud")


def configure_rotating_logger(log_path=LOG_FILE, max_bytes=1_048_576, backup_count=3):
    """Configures a rotating file logger without leaking credentials."""
    if logger.handlers:
        return logger
    logger.setLevel(logging.INFO)
    logger.propagate = False
    try:
        os.makedirs(os.path.dirname(log_path) or ".", exist_ok=True)
        fh = RotatingFileHandler(log_path, maxBytes=max_bytes, backupCount=backup_count, encoding="utf-8")
        fh.setFormatter(logging.Formatter("%(asctime)s [%(levelname)s] %(message)s"))
        logger.addHandler(fh)
    except OSError:
        logger.addHandler(logging.NullHandler())
    return logger


def enable_high_dpi_awareness():
    """Enables crisp Windows High-DPI rendering safely (no-op on non-Windows)."""
    if os.name != "nt":
        return False
    try:
        import ctypes

        try:
            ctypes.windll.shcore.SetProcessDpiAwareness(1)
            return True
        except Exception:
            ctypes.windll.user32.SetProcessDPIAware()
            return True
    except Exception:
        return False


def compute_backoff_sec(attempt, base_sec=1.5, max_sec=30.0, jitter_frac=0.2, rng=None):
    """Bounded exponential backoff with jitter for reconnect retries."""
    att = max(0, int(attempt))
    delay = min(float(max_sec), float(base_sec) * (2.0 ** min(att, 10)))
    r = rng if rng is not None else random
    spread = delay * float(jitter_frac)
    return max(0.1, delay + r.uniform(-spread, spread))


def _deep_merge_defaults(target, defaults):
    changed = False
    for k, v in defaults.items():
        if k not in target:
            target[k] = json.loads(json.dumps(v))
            changed = True
        elif isinstance(v, dict) and isinstance(target[k], dict):
            if _deep_merge_defaults(target[k], v):
                changed = True
    return changed


def _sanitize_delays(cfg):
    delays = cfg.get("ai_delays")
    if not isinstance(delays, dict):
        delays = {}
    for key, fallback in (("slouch_delay", 5), ("drowsy_delay", 3), ("phone_delay", 10)):
        val = delays.get(key, fallback)
        try:
            ival = int(val)
        except (TypeError, ValueError):
            ival = fallback
        delays[key] = max(1, ival)
    cfg["ai_delays"] = delays


def _validate_network_and_aws(cfg):
    changed = False
    net = cfg.get("network")
    if not isinstance(net, dict):
        net = json.loads(json.dumps(DEFAULT_CONFIG["network"]))
        cfg["network"] = net
        changed = True
    try:
        port = int(net.get("udp_port", 4210))
        if not (1 <= port <= 65535):
            raise ValueError("port range")
        if net.get("udp_port") != port:
            net["udp_port"] = port
            changed = True
    except (TypeError, ValueError):
        net["udp_port"] = 4210
        changed = True
    try:
        hb = float(net.get("cloud_heartbeat_sec", 30.0))
        if not math.isfinite(hb) or hb < 1.0:
            raise ValueError("hb range")
        if net.get("cloud_heartbeat_sec") != hb:
            net["cloud_heartbeat_sec"] = hb
            changed = True
    except (TypeError, ValueError):
        net["cloud_heartbeat_sec"] = 30.0
        changed = True
    try:
        delta = int(net.get("score_delta_threshold", 5))
        if delta < 1 or delta > 100:
            raise ValueError("delta range")
        if net.get("score_delta_threshold") != delta:
            net["score_delta_threshold"] = delta
            changed = True
    except (TypeError, ValueError):
        net["score_delta_threshold"] = 5
        changed = True

    aws = cfg.get("aws")
    if not isinstance(aws, dict):
        aws = json.loads(json.dumps(DEFAULT_CONFIG["aws"]))
        cfg["aws"] = aws
        changed = True
    try:
        aport = int(aws.get("port", 8883))
        if not (1 <= aport <= 65535):
            raise ValueError("aws port range")
        if aws.get("port") != aport:
            aws["port"] = aport
            changed = True
    except (TypeError, ValueError):
        aws["port"] = 8883
        changed = True
    if not isinstance(aws.get("endpoint"), str):
        aws["endpoint"] = DEFAULT_CONFIG["aws"]["endpoint"]
        changed = True
    if not isinstance(cfg.get("device_id"), str) or not cfg["device_id"].strip():
        cfg["device_id"] = DEFAULT_CONFIG["device_id"]
        changed = True
    return changed


def write_json_atomic(path, data):
    """Atomically writes JSON using temp file + fsync + os.replace."""
    target_dir = os.path.dirname(path) or "."
    os.makedirs(target_dir, exist_ok=True)
    fd, tmp_path = tempfile.mkstemp(dir=target_dir, prefix=".cfg_", suffix=".tmp")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as tmp_f:
            json.dump(data, tmp_f, indent=4)
            tmp_f.flush()
            try:
                os.fsync(tmp_f.fileno())
            except OSError:
                pass
        os.replace(tmp_path, path)
    except Exception:
        if os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass
        raise


def load_or_create_config(config_path=CONFIG_FILE, certs_dir=CERTS_DIR, models_dir=MODELS_DIR):
    os.makedirs(certs_dir, exist_ok=True)
    os.makedirs(models_dir, exist_ok=True)

    if not os.path.exists(config_path):
        cfg = json.loads(json.dumps(DEFAULT_CONFIG))
        _sanitize_delays(cfg)
        _validate_network_and_aws(cfg)
        write_json_atomic(config_path, cfg)
        return cfg

    try:
        with open(config_path, "r", encoding="utf-8") as f:
            cfg = json.load(f)
        if not isinstance(cfg, dict):
            cfg = json.loads(json.dumps(DEFAULT_CONFIG))
    except Exception as exc:
        msg = f"[CONFIG WARNING] Failed reading config ({type(exc).__name__}). Using safe defaults."
        print(msg)
        logger.warning(msg)
        cfg = json.loads(json.dumps(DEFAULT_CONFIG))

    changed = _deep_merge_defaults(cfg, DEFAULT_CONFIG)
    old_delays = dict(cfg.get("ai_delays", {})) if isinstance(cfg.get("ai_delays"), dict) else None
    _sanitize_delays(cfg)
    if cfg["ai_delays"] != old_delays:
        changed = True
    if _validate_network_and_aws(cfg):
        changed = True

    if changed:
        write_json_atomic(config_path, cfg)
    return cfg


# ==========================================
# --- 1. SETTINGS & STATE ---
# ==========================================
# modes: "BALANCED" (default best-fit) | "ECO_BG" (low-need background mode for daily work)
app_config = json.loads(json.dumps(DEFAULT_CONFIG))
root = None

state = {
    "current_user": "Om Kasvala",
    "bg_mode": "BALANCED",
    "slouch_delay": app_config["ai_delays"]["slouch_delay"],
    "drowsy_delay": app_config["ai_delays"]["drowsy_delay"],
    "phone_delay": app_config["ai_delays"]["phone_delay"],
    "paused": False,
    "running": True,
}

# Compact sidebar buttons:
# Row 1: PAUSE AI (full width)
# Row 2: SYNC (left) | MODE (right - choose BALANCED vs ECO_BG)
# Row 3: DELAYS (left) | EXIT (right - 2-click arm)
SIDEBAR_BUTTONS = {
    "PAUSE": (SX1, 356, SX2, 396),
    "SYNC": (SX1, 404, SX1 + 94, 442),
    "MODE": (SX1 + 102, 404, SX2, 442),
    "SETTING": (SX1, 450, SX1 + 94, 488),
    "EXIT": (SX1 + 102, 450, SX2, 488),
}


# ==========================================
# --- 2. LOCAL DATABASE (WAL + ASYNC BATCH) ---
# ==========================================
def init_db(db_path=DB_PATH):
    db_dir = os.path.dirname(db_path)
    if db_dir:
        os.makedirs(db_dir, exist_ok=True)
    conn = sqlite3.connect(db_path, timeout=5.0, check_same_thread=False)
    cursor = conn.cursor()
    try:
        cursor.execute("PRAGMA journal_mode=WAL;")
        cursor.execute("PRAGMA synchronous=NORMAL;")
        cursor.execute("PRAGMA busy_timeout=5000;")
    except sqlite3.Error as exc:
        logger.warning("SQLite pragma setup warning: %s", exc)
    cursor.execute(
        """
        CREATE TABLE IF NOT EXISTS session_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            user TEXT,
            timestamp DATETIME DEFAULT CURRENT_TIMESTAMP,
            ai_state TEXT,
            synced_to_cloud BOOLEAN DEFAULT 0
        )
        """
    )
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_session_logs_synced_id ON session_logs(synced_to_cloud, id)")
    cursor.execute("CREATE INDEX IF NOT EXISTS idx_session_logs_timestamp ON session_logs(timestamp)")
    conn.commit()
    return conn


class AsyncDbWriter:
    """Off-thread batched SQLite writer preserving schema and PUBACK-only sync semantics."""

    def __init__(self, conn, lock, batch_size=25, flush_interval_sec=0.5, max_queue=4096):
        self._conn = conn
        self._lock = lock
        self._batch_size = max(1, int(batch_size))
        self._flush_interval = max(0.05, float(flush_interval_sec))
        self._queue = queue.Queue(maxsize=max_queue)
        self._stop_event = threading.Event()
        self._flush_event = threading.Event()
        self._flush_done = threading.Event()
        self._thread = None
        self.dropped_count = 0
        self.written_count = 0
        self.failed_commits = 0
        self.last_error = ""
        self._started = False

    def is_alive(self):
        return bool(self._thread is not None and self._thread.is_alive())

    @property
    def has_error(self):
        return bool(self.failed_commits > 0 or self.dropped_count > 0 or (self._started and not self._stop_event.is_set() and not self.is_alive()))

    def start(self):
        if self._thread is None or not self._thread.is_alive():
            self._stop_event.clear()
            self._started = True
            self._thread = threading.Thread(target=self._run, name="deskbot-db-writer", daemon=True)
            self._thread.start()

    def enqueue(self, user_name, ai_state):
        try:
            self._queue.put_nowait((str(user_name), str(ai_state)))
            return True
        except queue.Full:
            # Never silently drop durable rows: attempt bounded sync fallback first.
            try:
                self._commit_batch([(str(user_name), str(ai_state))])
                return True
            except Exception as exc:
                self.dropped_count += 1
                self.failed_commits += 1
                self.last_error = f"{type(exc).__name__}: {exc}"
                logger.error("DB writer queue full and fallback failed: %s", self.last_error)
                return False

    def _commit_batch(self, batch):
        if not batch:
            return
        with self._lock:
            cur = self._conn.cursor()
            cur.executemany(
                "INSERT INTO session_logs (user, ai_state, synced_to_cloud) VALUES (?, ?, 0)",
                batch,
            )
            self._conn.commit()
        self.written_count += len(batch)

    def _drain_pending(self, max_items=None):
        batch = []
        while max_items is None or len(batch) < max_items:
            try:
                batch.append(self._queue.get_nowait())
            except queue.Empty:
                break
        if batch:
            try:
                self._commit_batch(batch)
            except Exception as exc:
                self.failed_commits += 1
                self.last_error = f"{type(exc).__name__}: {exc}"
                logger.error("SQLite batch commit failed: %s", self.last_error)

    def _run(self):
        pending = []
        last_flush = time.monotonic()
        while not self._stop_event.is_set() or not self._queue.empty() or pending:
            timeout = max(0.02, self._flush_interval - (time.monotonic() - last_flush))
            try:
                item = self._queue.get(timeout=timeout)
                pending.append(item)
            except queue.Empty:
                pass

            now_m = time.monotonic()
            should_flush = (
                len(pending) >= self._batch_size
                or (pending and (now_m - last_flush) >= self._flush_interval)
                or self._flush_event.is_set()
                or self._stop_event.is_set()
            )
            if should_flush:
                while len(pending) < self._batch_size * 4:
                    try:
                        pending.append(self._queue.get_nowait())
                    except queue.Empty:
                        break
                if pending:
                    try:
                        self._commit_batch(pending)
                    except Exception as exc:
                        self.failed_commits += 1
                        self.last_error = f"{type(exc).__name__}: {exc}"
                        logger.error("SQLite async commit failed: %s", self.last_error)
                    pending.clear()
                last_flush = now_m
                if self._flush_event.is_set() and self._queue.empty():
                    self._flush_event.clear()
                    self._flush_done.set()

    def flush(self, timeout=2.0):
        if self._thread is not None and self._thread.is_alive():
            self._flush_done.clear()
            self._flush_event.set()
            self._flush_done.wait(timeout=timeout)
        else:
            self._drain_pending()

    def stop(self, timeout=2.0):
        self._stop_event.set()
        if self._thread is not None and self._thread.is_alive():
            self._thread.join(timeout=timeout)
        self._drain_pending()


MAX_ACKED_QUEUE = 512
MAX_BATCH_TX_QUEUE = 256
MAX_AI_DELAY_QUEUE = 32

db_conn = None
db_lock = threading.Lock()
db_writer = None
acked_row_ids_queue = queue.Queue(maxsize=MAX_ACKED_QUEUE)
in_flight_batch_count = 0


def record_session_log(user_name, ai_state):
    """Records a state change asynchronously (falls back to direct write if writer inactive)."""
    if db_writer is not None:
        return db_writer.enqueue(user_name, ai_state)
    if db_conn is None:
        return False
    with db_lock:
        cur = db_conn.cursor()
        cur.execute(
            "INSERT INTO session_logs (user, ai_state, synced_to_cloud) VALUES (?, ?, 0)",
            (user_name, ai_state),
        )
        db_conn.commit()
    return True


def flush_acked_rows_on_main_thread():
    """Marks rows synced only after actual MQTT PUBACK arrives from broker."""
    ids_to_mark = []
    while True:
        try:
            batch_ids = acked_row_ids_queue.get_nowait()
            for rid in batch_ids:
                ids_to_mark.append((rid,))
        except queue.Empty:
            break

    if ids_to_mark and db_conn is not None:
        with db_lock:
            cur = db_conn.cursor()
            cur.executemany("UPDATE session_logs SET synced_to_cloud = 1 WHERE id = ?", ids_to_mark)
            db_conn.commit()
        logger.info("PUBACK confirmed: marked %d session_logs row(s) synced_to_cloud=1.", len(ids_to_mark))
    while not ai_delay_update_queue.empty():
        try:
            new_delays = ai_delay_update_queue.get_nowait()
            state["slouch_delay"] = int(new_delays["slouch_delay"])
            state["drowsy_delay"] = int(new_delays["drowsy_delay"])
            state["phone_delay"] = int(new_delays["phone_delay"])
            _set_toast("REMOTE AI DELAYS APPLIED", (52, 211, 153), 2.0)
        except queue.Empty:
            break


# ==========================================
# --- 3. HYBRID NETWORK ENGINE ---
# ==========================================
AWS_ENDPOINT = app_config["aws"]["endpoint"]
AWS_PORT = int(app_config["aws"]["port"])
AWS_CLIENT_ID = app_config["device_id"] + "_Laptop"
AWS_LIVE_TOPIC = "deskbot/posture/live"
AWS_SYNC_TOPIC = "deskbot/analytics/sync"
AWS_AI_DELAYS_SET_TOPIC = "deskbot/ai/delays/set"
AWS_AI_DELAYS_ACK_TOPIC = "deskbot/ai/delays/ack"
AWS_AI_DELAYS_STATE_TOPIC = "deskbot/ai/delays/state"
AWS_HUD_STATE_TOPIC = "deskbot/hud/state"
AWS_HUD_CMD_TOPIC = "deskbot/hud/cmd"

UDP_IP = app_config["network"].get("udp_broadcast_ip", "255.255.255.255")
UDP_PORT = int(app_config["network"].get("udp_port", 4210))
HEARTBEAT_SEC = float(app_config["network"].get("cloud_heartbeat_sec", 30.0))
SCORE_DELTA_THRESHOLD = int(app_config["network"].get("score_delta_threshold", 5))

udp_sock = None
mqtt_client = None

udp_send_failures = 0
last_udp_err_time = 0.0


def encode_live_payload(payload_dict, max_bytes=MAX_LIVE_PAYLOAD_BYTES):
    """Encodes a compact UTF-8 JSON live payload and enforces ESP8266 256B UDP safety bound."""
    raw_bytes = json.dumps(payload_dict, separators=(",", ":")).encode("utf-8")
    if len(raw_bytes) > max_bytes:
        raise ValueError(f"Live payload exceeds ESP8266 safe bound ({len(raw_bytes)} > {max_bytes} bytes)")
    return raw_bytes


def broadcast_lan_udp(payload_dict):
    """Non-blocking LAN UDP broadcast preserving existing keys and port."""
    global udp_send_failures, last_udp_err_time, last_udp_ok_mono
    if udp_sock is None:
        return False
    try:
        raw_bytes = encode_live_payload(payload_dict)
        udp_sock.sendto(raw_bytes, (UDP_IP, UDP_PORT))
        last_udp_ok_mono = time.monotonic()
        return True
    except (OSError, ValueError) as exc:
        udp_send_failures += 1
        now_m = time.monotonic()
        if now_m - last_udp_err_time > 15.0:
            err_detail = getattr(exc, "strerror", None) or str(exc)
            print(f"[UDP INFO] Broadcast skipped ({err_detail}).")
            logger.info("UDP broadcast skipped: %s", err_detail)
            last_udp_err_time = now_m
        return False


def compute_link_health(
    aws_is_connected,
    last_aws_ok_ts,
    last_udp_ok_ts,
    now_mono,
    lan_ttl_sec=10.0,
    aws_ttl_sec=45.0,
):
    """Returns (lan_ok: bool, aws_state: 'LIVE'|'WAIT'|'OFF') from actual recent traffic."""
    lan_ok = last_udp_ok_ts > 0.0 and (now_mono - last_udp_ok_ts) <= lan_ttl_sec
    if not aws_is_connected:
        aws_state = "OFF"
    elif last_aws_ok_ts > 0.0 and (now_mono - last_aws_ok_ts) <= aws_ttl_sec:
        aws_state = "LIVE"
    else:
        aws_state = "WAIT"
    return lan_ok, aws_state


aws_connected = False
last_udp_ok_mono = 0.0
last_aws_ok_mono = 0.0
mqtt_configured = False
initial_connect_done = False
publish_attempts = 0
publish_accepted = 0
publish_acked = 0
publish_failed = 0
live_updates_coalesced = 0
historical_batches_pending = 0

live_tx_queue = queue.Queue(maxsize=8)
batch_tx_queue = queue.Queue(maxsize=MAX_BATCH_TX_QUEUE)
ai_delay_update_queue = queue.Queue(maxsize=MAX_AI_DELAY_QUEUE)
config_file_lock = threading.Lock()
pending_batch_lock = threading.Lock()
pending_batch_ack = {}
early_acked_mids = set()


def _refresh_pending_count_locked():
    global historical_batches_pending, in_flight_batch_count
    in_flight_batch_count = len(pending_batch_ack)
    historical_batches_pending = max(0, batch_tx_queue.qsize() + in_flight_batch_count)


def on_aws_offline():
    global aws_connected
    if aws_connected:
        print("[AWS] Wi-Fi / Broker disconnected. Switched seamlessly to Offline Mode.")
        logger.warning("AWS IoT broker disconnected; running in local offline mode.")
    aws_connected = False


def on_aws_online():
    global aws_connected, last_aws_ok_mono
    if not aws_connected:
        print("[AWS] Connection restored. Cloud telemetry active.")
        logger.info("AWS IoT broker connected.")
    aws_connected = True
    last_aws_ok_mono = time.monotonic()


def _on_puback(mid, *args):
    """Called when QoS 1 historical batch receives PUBACK from broker."""
    global publish_acked, last_aws_ok_mono
    try:
        mid_int = int(mid)
    except (TypeError, ValueError):
        return

    last_aws_ok_mono = time.monotonic()
    with pending_batch_lock:
        row_ids = pending_batch_ack.pop(mid_int, None)
        if row_ids is None:
            early_acked_mids.add(mid_int)
        else:
            publish_acked += 1
        _refresh_pending_count_locked()

    if row_ids:
        try:
            acked_row_ids_queue.put_nowait(row_ids)
        except queue.Full:
            logger.warning("ACK queue full; rows %s remain unsynced in SQLite for safe retry.", len(row_ids))


def _resolve_cert_pair(certs_dir):
    root_ca = os.path.join(certs_dir, "AmazonRootCA1.pem")
    if not os.path.exists(root_ca):
        return None, None, None
    cert_files = sorted(glob.glob(os.path.join(certs_dir, "*-certificate.pem.crt")))
    key_files = sorted(glob.glob(os.path.join(certs_dir, "*-private.pem.key")))
    if not cert_files or not key_files:
        return None, None, None
    cert_map = {os.path.basename(p).split("-certificate.pem.crt")[0]: p for p in cert_files}
    key_map = {os.path.basename(p).split("-private.pem.key")[0]: p for p in key_files}
    common_prefixes = sorted(set(cert_map.keys()) & set(key_map.keys()))
    if not common_prefixes:
        return None, None, None
    prefix = common_prefixes[-1]
    return root_ca, cert_map[prefix], key_map[prefix]


def _publish_retained_qos1(topic, payload_str):
    if mqtt_client is None:
        return
    try:
        paho = getattr(getattr(mqtt_client, "_mqtt_core", None), "_paho_client", None)
        if paho is not None:
            paho.publish(topic, payload_str, qos=1, retain=True)
            return
    except Exception:
        pass
    mqtt_client.publish(topic, payload_str, 1)


def _save_config_atomic(delays_dict):
    with config_file_lock:
        cfg_copy = json.loads(json.dumps(app_config))
        cfg_copy["ai_delays"] = {
            "slouch_delay": int(delays_dict["slouch_delay"]),
            "drowsy_delay": int(delays_dict["drowsy_delay"]),
            "phone_delay": int(delays_dict["phone_delay"]),
        }
        write_json_atomic(CONFIG_FILE, cfg_copy)
        app_config["ai_delays"] = dict(cfg_copy["ai_delays"])


def _publish_ai_delays_state():
    if not aws_connected or mqtt_client is None:
        return
    state_payload = json.dumps(
        {
            "device": app_config["device_id"],
            "schemaVersion": 1,
            "ai_delays": {
                "slouch_delay": int(app_config["ai_delays"]["slouch_delay"]),
                "drowsy_delay": int(app_config["ai_delays"]["drowsy_delay"]),
                "phone_delay": int(app_config["ai_delays"]["phone_delay"]),
            },
            "ts": int(time.time()),
        },
        separators=(",", ":"),
    )
    _publish_retained_qos1(AWS_AI_DELAYS_STATE_TOPIC, state_payload)


def validate_ai_delays_update(data, expected_device_id, current_delays):
    """Validates deskbot/ai/delays/set payload; returns merged delays dict or raises ValueError."""
    if not isinstance(data, dict):
        raise ValueError("Payload must be a JSON object")
    if data.get("device") != expected_device_id:
        raise ValueError("Device ID mismatch")
    delays = data.get("ai_delays")
    if not isinstance(delays, dict):
        raise ValueError("Missing or invalid 'ai_delays' object")
    allowed_keys = ("slouch_delay", "drowsy_delay", "phone_delay")
    if any(k not in allowed_keys for k in delays.keys()):
        raise ValueError("Unknown key in 'ai_delays'")

    new_delays = dict(current_delays)
    for k in allowed_keys:
        if k in delays:
            raw_v = delays[k]
            if isinstance(raw_v, bool):
                raise ValueError(f"{k} cannot be boolean")
            val = int(raw_v)
            if val < 1 or val > 300:
                raise ValueError(f"{k} out of range 1..300")
            new_delays[k] = val
    return new_delays


def _on_ai_delays_set_message(client, userdata, message):
    try:
        raw = message.payload.decode("utf-8")
        data = json.loads(raw)
        new_delays = validate_ai_delays_update(data, app_config["device_id"], app_config["ai_delays"])
        _save_config_atomic(new_delays)
        try:
            ai_delay_update_queue.put_nowait(new_delays)
        except queue.Full:
            try:
                ai_delay_update_queue.get_nowait()
                ai_delay_update_queue.put_nowait(new_delays)
            except Exception:
                pass

        ack_payload = json.dumps(
            {
                "device": app_config["device_id"],
                "requestId": str(data.get("requestId", "")),
                "status": "applied",
                "schemaVersion": 1,
                "ai_delays": new_delays,
            },
            separators=(",", ":"),
        )
        if mqtt_client is not None:
            mqtt_client.publish(AWS_AI_DELAYS_ACK_TOPIC, ack_payload, 1)
        _publish_ai_delays_state()
        logger.info("Applied remote AI delays update: %s", new_delays)
    except Exception as exc:
        print(f"[AWS AI DELAYS] Rejected invalid update: {exc}")
        logger.warning("Rejected invalid AI delays update: %s", exc)


hud_upd_status = "idle"
hud_upd_lock = threading.Lock()


class HudSelfUpdater:
    """Manages versioned HUD binaries under versions/<ver>/ separated from data/."""

    @staticmethod
    def stage_update(version: str, url: str, expected_sha256: str = "") -> str:
        if not version or not url.startswith("https://"):
            raise ValueError("Invalid HUD update version or non-HTTPS URL")
        target_dir = os.path.join(VERSIONS_DIR, version)
        os.makedirs(target_dir, exist_ok=True)
        stage_file = os.path.join(target_dir, "DeskBot_HUD_staged.bin")
        fd, tmp_path = tempfile.mkstemp(dir=target_dir, prefix=".hud_upd_")
        h = hashlib.sha256()
        try:
            resp = requests.get(url, timeout=30, stream=True)
            resp.raise_for_status()
            with os.fdopen(fd, "wb") as f:
                for chunk in resp.iter_content(chunk_size=65536):
                    if chunk:
                        f.write(chunk)
                        h.update(chunk)
            digest = h.hexdigest().lower()
            if expected_sha256 and digest != expected_sha256.strip().lower():
                raise ValueError("SHA-256 mismatch on staged HUD update")
            os.replace(tmp_path, stage_file)
            return stage_file
        except Exception:
            if os.path.exists(tmp_path):
                try:
                    os.remove(tmp_path)
                except OSError:
                    pass
            raise

    @staticmethod
    def record_active_version(version: str):
        os.makedirs(VERSIONS_DIR, exist_ok=True)
        marker = os.path.join(VERSIONS_DIR, "active_version.json")
        prev = None
        if os.path.exists(marker):
            try:
                with open(marker, "r", encoding="utf-8") as f:
                    prev = json.load(f).get("active")
            except Exception:
                prev = None
        write_json_atomic(marker, {"active": version, "previous": prev})

    @staticmethod
    def rollback_to_previous():
        marker = os.path.join(VERSIONS_DIR, "active_version.json")
        if not os.path.exists(marker):
            return None
        with open(marker, "r", encoding="utf-8") as f:
            data = json.load(f)
        prev = data.get("previous")
        if prev and os.path.isdir(os.path.join(VERSIONS_DIR, prev)):
            data["active"] = prev
            write_json_atomic(marker, data)
            return prev
        return None


def _publish_hud_state():
    if not aws_connected or mqtt_client is None:
        return
    with hud_upd_lock:
        status = hud_upd_status
    payload = json.dumps(
        {
            "device": app_config["device_id"],
            "version": HUD_VERSION,
            "build": HUD_BUILD,
            "upd_status": status,
            "ts": int(time.time()),
        },
        separators=(",", ":"),
    )
    _publish_retained_qos1(AWS_HUD_STATE_TOPIC, payload)


def _on_hud_cmd_message(client, userdata, message):
    global hud_upd_status
    try:
        data = json.loads(message.payload.decode("utf-8"))
        if not isinstance(data, dict) or data.get("cmd") != "update":
            return
        url = str(data.get("url", "")).strip()
        ver = str(data.get("version", "")).strip()
        sha = str(data.get("sha256", "")).strip()
        with hud_upd_lock:
            hud_upd_status = "updating"
        _publish_hud_state()

        if url and ver:
            HudSelfUpdater.stage_update(ver, url, sha)
            with hud_upd_lock:
                hud_upd_status = "ready"
            _set_toast("HUD UPDATE READY (RESTART WHEN IDLE)", (56, 189, 248), 3.0)
        else:
            with hud_upd_lock:
                hud_upd_status = "available"
            _set_toast("HUD UPDATE CHECKED", (56, 189, 248), 2.5)
        _publish_hud_state()
    except Exception as exc:
        with hud_upd_lock:
            hud_upd_status = "error"
        _publish_hud_state()
        print(f"[AWS HUD CMD] Update error: {exc}")
        logger.warning("HUD command update error: %s", type(exc).__name__)


def _try_connect_aws():
    global aws_connected, mqtt_configured, initial_connect_done
    if mqtt_client is None or "YOUR_NEW" in str(AWS_ENDPOINT) or not AWS_ENDPOINT:
        return False
    root_ca, cert_path, key_path = _resolve_cert_pair(CERTS_DIR)
    if not root_ca or not cert_path or not key_path:
        return False
    if not mqtt_configured:
        mqtt_client.configureCredentials(root_ca, key_path, cert_path)
        mqtt_configured = True
    ok = mqtt_client.connect()
    aws_connected = bool(ok)
    if aws_connected and not initial_connect_done:
        initial_connect_done = True
        try:
            mqtt_client.subscribe(AWS_AI_DELAYS_SET_TOPIC, 1, _on_ai_delays_set_message)
            mqtt_client.subscribe(AWS_HUD_CMD_TOPIC, 1, _on_hud_cmd_message)
            _publish_ai_delays_state()
            _publish_hud_state()
        except Exception as exc:
            print(f"[AWS AI DELAYS] Subscribe warning: {exc}")
            logger.warning("AWS subscribe warning: %s", type(exc).__name__)
        print("[AWS] Connected to IoT Core.")
        logger.info("Connected to AWS IoT Core.")
    return aws_connected


def _interruptible_sleep(duration_sec, stop_check):
    deadline = time.monotonic() + max(0.0, float(duration_sec))
    while stop_check():
        rem = deadline - time.monotonic()
        if rem <= 0:
            break
        time.sleep(min(0.1, rem))


def aws_worker_loop():
    """Background MQTT worker with jittered exponential backoff for initial connect."""
    global aws_connected, publish_attempts, publish_accepted, publish_acked, publish_failed
    last_aws_error_time = 0.0
    last_cert_warn_time = 0.0
    connect_attempt = 0

    while state["running"]:
        if not aws_connected and not initial_connect_done:
            try:
                if not _try_connect_aws():
                    now_m = time.monotonic()
                    if now_m - last_cert_warn_time > 20.0:
                        print(f"[AWS OFFLINE] Waiting for valid endpoint/certs in {CERTS_DIR}.")
                        logger.info("AWS offline: waiting for valid endpoint/certs.")
                        last_cert_warn_time = now_m
                    wait_s = compute_backoff_sec(connect_attempt, base_sec=2.0, max_sec=30.0)
                    connect_attempt += 1
                    _interruptible_sleep(wait_s, lambda: state["running"])
                    continue
                connect_attempt = 0
            except Exception as exc:
                now_m = time.monotonic()
                if now_m - last_aws_error_time > 15.0:
                    print(f"[AWS OFFLINE] Connection retry ({type(exc).__name__}).")
                    logger.warning("AWS connect retry (%s).", type(exc).__name__)
                    last_aws_error_time = now_m
                wait_s = compute_backoff_sec(connect_attempt, base_sec=2.0, max_sec=30.0)
                connect_attempt += 1
                _interruptible_sleep(wait_s, lambda: state["running"])
                continue

        if not aws_connected and initial_connect_done:
            _interruptible_sleep(0.5, lambda: state["running"])
            continue

        try:
            item = batch_tx_queue.get_nowait()
            topic, payload_str, row_ids = item
            publish_attempts += 1
            try:
                pkt_id = mqtt_client.publishAsync(topic, payload_str, 1, ackCallback=_on_puback)
                if pkt_id is False or pkt_id is None:
                    publish_failed += 1
                    batch_tx_queue.put(item)
                    with pending_batch_lock:
                        _refresh_pending_count_locked()
                    _interruptible_sleep(0.25, lambda: state["running"])
                else:
                    publish_accepted += 1
                    mid_int = int(pkt_id)
                    early_hit = False
                    with pending_batch_lock:
                        if mid_int in early_acked_mids:
                            early_acked_mids.discard(mid_int)
                            early_hit = True
                            publish_acked += 1
                        else:
                            pending_batch_ack[mid_int] = row_ids
                        _refresh_pending_count_locked()
                    if early_hit:
                        acked_row_ids_queue.put(row_ids)
            except Exception as exc:
                publish_failed += 1
                aws_connected = False
                batch_tx_queue.put(item)
                with pending_batch_lock:
                    _refresh_pending_count_locked()
                now_m = time.monotonic()
                if now_m - last_aws_error_time > 5.0:
                    print(f"[AWS Warning] Batch publish deferred ({type(exc).__name__}).")
                    logger.warning("Batch publish deferred (%s).", type(exc).__name__)
                    last_aws_error_time = now_m
                continue
        except queue.Empty:
            pass

        try:
            topic, payload_str = live_tx_queue.get(timeout=0.2)
        except queue.Empty:
            continue

        if not aws_connected:
            try:
                live_tx_queue.put_nowait((topic, payload_str))
            except queue.Full:
                pass
            continue

        publish_attempts += 1
        try:
            ok = mqtt_client.publish(topic, payload_str, 0)
            if ok is False:
                publish_failed += 1
            else:
                publish_accepted += 1
                last_aws_ok_mono = time.monotonic()
        except Exception as exc:
            publish_failed += 1
            aws_connected = False
            now_m = time.monotonic()
            if now_m - last_aws_error_time > 5.0:
                print(f"[AWS Warning] Live publish interrupted ({type(exc).__name__}). Entering Offline Mode.")
                logger.warning("Live publish interrupted (%s).", type(exc).__name__)
                last_aws_error_time = now_m


def enqueue_live_publish(topic, payload_dict):
    """Non-blocking live QoS 0 enqueue; coalesces stale live items if full."""
    global live_updates_coalesced
    if not aws_connected:
        return False
    try:
        payload_str = encode_live_payload(payload_dict).decode("utf-8")
    except ValueError as exc:
        logger.warning("Rejected oversized live payload: %s", exc)
        return False
    try:
        live_tx_queue.put_nowait((topic, payload_str))
        return True
    except queue.Full:
        try:
            live_tx_queue.get_nowait()
            live_updates_coalesced += 1
            live_tx_queue.put_nowait((topic, payload_str))
            return True
        except Exception:
            return False


def enqueue_batch_publish(topic, payload_dict, row_ids):
    """Enqueues a historical QoS 1 batch without dropping older batches."""
    if not aws_connected:
        return False
    payload_str = json.dumps(payload_dict, separators=(",", ":"))
    if len(payload_str.encode("utf-8")) > MAX_AWS_PAYLOAD_BYTES:
        print("[AWS Warning] Batch payload exceeded safe size limit.")
        logger.warning("Batch payload exceeded safe size limit (%d bytes).", len(payload_str.encode("utf-8")))
        return False
    try:
        batch_tx_queue.put_nowait((topic, payload_str, list(row_ids)))
    except queue.Full:
        logger.warning("Batch TX queue full (%d); leaving rows safely unsynced in SQLite.", MAX_BATCH_TX_QUEUE)
        return False
    with pending_batch_lock:
        _refresh_pending_count_locked()
    return True


def _init_runtime_resources():
    """Initializes config, Tk root, DB writer, UDP socket, and MQTT client lazily (not on import)."""
    global app_config, root, db_conn, db_writer, udp_sock, mqtt_client
    global AWS_ENDPOINT, AWS_PORT, AWS_CLIENT_ID, UDP_IP, UDP_PORT, HEARTBEAT_SEC, SCORE_DELTA_THRESHOLD

    configure_rotating_logger()
    enable_high_dpi_awareness()

    app_config = load_or_create_config()
    state["slouch_delay"] = app_config["ai_delays"]["slouch_delay"]
    state["drowsy_delay"] = app_config["ai_delays"]["drowsy_delay"]
    state["phone_delay"] = app_config["ai_delays"]["phone_delay"]

    root = tk.Tk()
    root.withdraw()

    if "YOUR_NEW" in str(app_config["aws"].get("endpoint", "")):
        user_endpoint = simpledialog.askstring(
            "DeskBot AWS Setup",
            "Welcome to DeskBot OS!\n\nPlease paste your AWS IoT Endpoint here:\n(Found in AWS Console -> IoT Core -> Settings -> Device data endpoint)",
            parent=root,
        )
        if user_endpoint and user_endpoint.strip():
            app_config["aws"]["endpoint"] = user_endpoint.strip()
            write_json_atomic(CONFIG_FILE, app_config)
            print("[SETUP] AWS Endpoint saved permanently!")
            logger.info("AWS endpoint saved via first-run setup dialog.")
        else:
            print("[WARNING] No endpoint provided. Running in Local LAN Offline Mode.")

    AWS_ENDPOINT = app_config["aws"]["endpoint"]
    AWS_PORT = int(app_config["aws"]["port"])
    AWS_CLIENT_ID = app_config["device_id"] + "_Laptop"
    UDP_IP = app_config["network"].get("udp_broadcast_ip", "255.255.255.255")
    UDP_PORT = int(app_config["network"].get("udp_port", 4210))
    HEARTBEAT_SEC = float(app_config["network"].get("cloud_heartbeat_sec", 30.0))
    SCORE_DELTA_THRESHOLD = int(app_config["network"].get("score_delta_threshold", 5))

    db_conn = init_db(DB_PATH)
    db_writer = AsyncDbWriter(db_conn, db_lock)
    db_writer.start()

    udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    udp_sock.setblocking(False)

    mqtt_client = AWSIoTMQTTClient(AWS_CLIENT_ID)
    mqtt_client.configureEndpoint(AWS_ENDPOINT, AWS_PORT)
    mqtt_client.configureAutoReconnectBackoffTime(1, 16, 10)
    mqtt_client.configureOfflinePublishQueueing(0)
    mqtt_client.configureDrainingFrequency(2)
    mqtt_client.configureConnectDisconnectTimeout(5)
    mqtt_client.configureMQTTOperationTimeout(3)
    try:
        mqtt_client.onOffline = on_aws_offline
        mqtt_client.onOnline = on_aws_online
    except Exception:
        pass


# ==========================================
# --- 4. UI MOUSE & MODAL CALLBACKS ---
# ==========================================
last_click_time = 0.0
_toast_lock = threading.Lock()
ui_state = {
    "hover": None,
    "exit_armed_mono": -9.0,
    "debug": False,
    "toast_text": "",
    "toast_until_mono": 0.0,
    "toast_color": (56, 189, 248),
}


def _set_toast(text, color=(56, 189, 248), duration_sec=2.0):
    with _toast_lock:
        ui_state["toast_text"] = text
        ui_state["toast_color"] = color
        ui_state["toast_until_mono"] = time.monotonic() + duration_sec


def _get_active_toast(now_m):
    with _toast_lock:
        if ui_state["toast_text"] and now_m < ui_state["toast_until_mono"]:
            return ui_state["toast_text"], ui_state["toast_color"]
        return "", None


def _toggle_bg_mode():
    if state["bg_mode"] == "BALANCED":
        state["bg_mode"] = "ECO_BG"
        _set_toast("MODE: ECO BG (LOW OVERHEAD)", (52, 211, 153), 2.0)
    else:
        state["bg_mode"] = "BALANCED"
        _set_toast("MODE: BALANCED (BEST FIT)", (56, 189, 248), 2.0)


def _hit_test(x, y):
    for name, (x1, y1, x2, y2) in SIDEBAR_BUTTONS.items():
        if (x1 - HIT_SLOP) <= x <= (x2 + HIT_SLOP) and (y1 - HIT_SLOP) <= y <= (y2 + HIT_SLOP):
            return name
    return None


def _run_modal_with_pause(fn):
    was_paused = state["paused"]
    state["paused"] = True
    try:
        return fn()
    finally:
        state["paused"] = was_paused


def mouse_click(event, x, y, flags, param):
    global last_click_time

    if event == cv2.EVENT_MOUSEMOVE:
        ui_state["hover"] = _hit_test(x, y)
        return

    if event != cv2.EVENT_LBUTTONDOWN:
        return

    current_m = time.monotonic()
    if current_m - last_click_time < 0.35:
        return
    last_click_time = current_m

    action = _hit_test(x, y)
    if not action:
        return

    if action == "PAUSE":
        state["paused"] = not state["paused"]
        _set_toast("AI PAUSED" if state["paused"] else "AI RESUMED", (251, 191, 36), 1.5)

    elif action == "MODE":
        _toggle_bg_mode()

    elif action == "SETTING":
        def _ask_delays():
            sl = simpledialog.askinteger("Settings", "Slouch Delay (seconds, min 1):", initialvalue=state["slouch_delay"], minvalue=1, parent=root)
            dr = simpledialog.askinteger("Settings", "Drowsy Delay (seconds, min 1):", initialvalue=state["drowsy_delay"], minvalue=1, parent=root)
            ph = simpledialog.askinteger("Settings", "Phone Delay (seconds, min 1):", initialvalue=state["phone_delay"], minvalue=1, parent=root)
            return sl, dr, ph

        sl, dr, ph = _run_modal_with_pause(_ask_delays)
        new_delays = dict(app_config["ai_delays"])
        if sl is not None:
            new_delays["slouch_delay"] = max(1, sl)
        if dr is not None:
            new_delays["drowsy_delay"] = max(1, dr)
        if ph is not None:
            new_delays["phone_delay"] = max(1, ph)
        _save_config_atomic(new_delays)
        state["slouch_delay"] = new_delays["slouch_delay"]
        state["drowsy_delay"] = new_delays["drowsy_delay"]
        state["phone_delay"] = new_delays["phone_delay"]
        _set_toast("DELAYS UPDATED", (52, 211, 153), 1.6)

    elif action == "SYNC":
        if not aws_connected:
            _set_toast("OFFLINE - SAVED LOCALLY", (251, 191, 36), 2.2)
            return

        if in_flight_batch_count > 0 or batch_tx_queue.qsize() > 0:
            _set_toast("SYNC IN PROGRESS", (56, 189, 248), 2.0)
            return

        if db_writer is not None:
            db_writer.flush(timeout=1.5)

        with db_lock:
            cursor = db_conn.cursor()
            cursor.execute("SELECT id, user, timestamp, ai_state FROM session_logs WHERE synced_to_cloud = 0 ORDER BY id ASC")
            rows = cursor.fetchall()

        if rows:
            batch_size = 50
            batches_queued = 0
            total_queued_rows = 0

            for i in range(0, len(rows), batch_size):
                chunk = rows[i : i + batch_size]
                batch_ids = [r[0] for r in chunk]
                batch_payload = {
                    "device": app_config["device_id"],
                    "batch_ts": int(time.time()),
                    "records": [{"id": r[0], "user": r[1], "time": r[2], "state": r[3]} for r in chunk],
                }
                if enqueue_batch_publish(AWS_SYNC_TOPIC, batch_payload, batch_ids):
                    batches_queued += 1
                    total_queued_rows += len(batch_ids)

            if batches_queued > 0:
                _set_toast(f"QUEUED {total_queued_rows} LOGS ({batches_queued} BATCH)", (52, 211, 153), 2.2)
        else:
            _set_toast("ALL LOGS SYNCED", (52, 211, 153), 1.8)

    elif action == "EXIT":
        if (current_m - ui_state["exit_armed_mono"]) < 3.0:
            state["running"] = False
        else:
            ui_state["exit_armed_mono"] = current_m
            _set_toast("CLICK EXIT AGAIN TO QUIT", (248, 113, 113), 2.5)


# ==========================================
# --- 5. CAMERA, GEOMETRY & MODEL UTILITIES ---
# ==========================================
def open_camera_with_fallback(index=0, width=CAM_W, height=CAM_H, video_capture_cls=None):
    """Opens camera using optimal Windows backend (CAP_DSHOW -> CAP_MSMF -> default)."""
    vc_cls = video_capture_cls or cv2.VideoCapture
    backends = []
    if os.name == "nt":
        for name in ("CAP_DSHOW", "CAP_MSMF"):
            val = getattr(cv2, name, None)
            if val is not None:
                backends.append(val)
    backends.append(None)

    for backend in backends:
        cap = None
        try:
            cap = vc_cls(index) if backend is None else vc_cls(index, backend)
            if cap is not None and cap.isOpened():
                cap.set(cv2.CAP_PROP_FRAME_WIDTH, width)
                cap.set(cv2.CAP_PROP_FRAME_HEIGHT, height)
                return cap
        except Exception:
            pass
        if cap is not None:
            try:
                cap.release()
            except Exception:
                pass
    return None


class SingleInstanceGuard:
    """Windows named-mutex single-instance guard with explicit env bypass for tests."""

    DEFAULT_MUTEX_NAME = "Local\\DeskBot_HUD_SingleInstance"
    BYPASS_ENV = "DESKBOT_ALLOW_MULTI_INSTANCE"
    ERROR_ALREADY_EXISTS = 183

    def __init__(self, name=DEFAULT_MUTEX_NAME, bypass_env=BYPASS_ENV):
        self.name = name
        self.bypass_env = bypass_env
        self._handle = None
        self.acquired = False

    def acquire(self):
        if os.environ.get(self.bypass_env) == "1" or os.name != "nt":
            self.acquired = True
            return True
        try:
            import ctypes
            from ctypes import wintypes

            kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
            kernel32.CreateMutexW.argtypes = [wintypes.LPVOID, wintypes.BOOL, wintypes.LPCWSTR]
            kernel32.CreateMutexW.restype = wintypes.HANDLE
            kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
            kernel32.CloseHandle.restype = wintypes.BOOL

            handle = kernel32.CreateMutexW(None, False, self.name)
            last_err = ctypes.get_last_error()
            if not handle:
                self.acquired = True
                return True
            if last_err == self.ERROR_ALREADY_EXISTS:
                kernel32.CloseHandle(handle)
                self.acquired = False
                return False
            self._handle = handle
            self._kernel32 = kernel32
            self.acquired = True
            return True
        except Exception as exc:
            logger.warning("SingleInstanceGuard unavailable (%s); continuing.", type(exc).__name__)
            self.acquired = True
            return True

    def release(self):
        if self._handle is not None:
            try:
                self._kernel32.CloseHandle(self._handle)
            except Exception:
                pass
            self._handle = None
        self.acquired = False


def compute_frame_fingerprint(frame):
    """Lightweight strided-pixel hash for detecting frozen/repeated camera frames."""
    if frame is None or getattr(frame, "size", 0) == 0:
        return None
    sample = frame[::16, ::16]
    return hashlib.blake2b(sample.tobytes(), digest_size=8).digest()


class LatestFrameCapture:
    """Bounded latest-frame-only capture worker with frozen-frame & sleep/resume reconnect."""

    def __init__(
        self,
        index=0,
        width=CAM_W,
        height=CAM_H,
        opener=None,
        max_consecutive_fail=5,
        frozen_timeout_sec=4.0,
        frozen_min_frames=20,
    ):
        self._index = index
        self._width = width
        self._height = height
        self._opener = opener or open_camera_with_fallback
        self._max_fail = max(1, int(max_consecutive_fail))
        self._frozen_timeout_sec = max(0.2, float(frozen_timeout_sec))
        self._frozen_min_frames = max(2, int(frozen_min_frames))
        self._lock = threading.Lock()
        self._latest_frame = None
        self._seq = 0
        self._reconnecting = False
        self._reconnect_reason = ""
        self._pending_reconnect_reason = ""
        self._force_reconnect_event = threading.Event()
        self._cap = None
        self._stop_event = threading.Event()
        self._thread = None
        self.frames_captured = 0
        self.reconnect_attempts = 0
        self.frozen_triggers = 0

    def request_reconnect(self, reason="manual"):
        """Requests camera reopen without disturbing DB or MQTT worker threads."""
        with self._lock:
            self._pending_reconnect_reason = str(reason)
            self._reconnect_reason = str(reason)
            self._reconnecting = True
        self._force_reconnect_event.set()

    def get_reconnect_reason(self):
        with self._lock:
            return self._reconnect_reason

    def start(self, initial_cap=None):
        if initial_cap is not None:
            self._cap = initial_cap
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run, name="deskbot-cam-capture", daemon=True)
        self._thread.start()

    def get_latest(self, last_seq=-1):
        """Returns (frame_or_None, seq, reconnecting) without blocking."""
        with self._lock:
            if self._seq == last_seq:
                return None, self._seq, self._reconnecting
            return self._latest_frame, self._seq, self._reconnecting

    def _release_cap(self):
        if self._cap is not None:
            try:
                self._cap.release()
            except Exception:
                pass
            self._cap = None

    def _run(self):
        consecutive_fails = 0
        reconnect_attempt = 0
        last_fp = None
        frozen_since_mono = None
        frozen_count = 0
        while not self._stop_event.is_set():
            if self._force_reconnect_event.is_set():
                self._force_reconnect_event.clear()
                with self._lock:
                    req_reason = self._pending_reconnect_reason or self._reconnect_reason or "requested"
                    self._pending_reconnect_reason = ""
                    self._reconnect_reason = req_reason
                    self._reconnecting = True
                logger.warning("Camera reconnect requested (%s).", req_reason)
                self._release_cap()
                last_fp = None
                frozen_since_mono = None
                frozen_count = 0
                consecutive_fails = 0

            if self._cap is None:
                with self._lock:
                    self._reconnecting = True
                wait_s = compute_backoff_sec(reconnect_attempt, base_sec=0.5, max_sec=5.0)
                reconnect_attempt += 1
                self.reconnect_attempts += 1
                if self._stop_event.wait(timeout=wait_s):
                    break
                new_cap = self._opener(self._index, self._width, self._height)
                if new_cap is not None and new_cap.isOpened():
                    self._cap = new_cap
                    consecutive_fails = 0
                    reconnect_attempt = 0
                    last_fp = None
                    frozen_since_mono = None
                    frozen_count = 0
                    with self._lock:
                        self._reconnecting = False
                        self._reconnect_reason = ""
                    logger.info("Camera reconnected.")
                continue

            try:
                ret, frame = self._cap.read()
            except Exception:
                ret, frame = False, None

            if not ret or frame is None or getattr(frame, "size", 0) == 0:
                consecutive_fails += 1
                if consecutive_fails >= self._max_fail:
                    logger.warning("Camera stream lost (%d consecutive fails); reconnecting.", consecutive_fails)
                    self._release_cap()
                    last_fp = None
                    frozen_since_mono = None
                    frozen_count = 0
                    with self._lock:
                        self._reconnecting = True
                        self._reconnect_reason = "signal_lost"
                else:
                    self._stop_event.wait(timeout=0.02)
                continue

            now_m = time.monotonic()
            fp = compute_frame_fingerprint(frame)
            if fp is not None and fp == last_fp:
                frozen_count += 1
                if frozen_since_mono is None:
                    frozen_since_mono = now_m
                if (
                    frozen_count >= self._frozen_min_frames
                    and (now_m - frozen_since_mono) >= self._frozen_timeout_sec
                ):
                    self.frozen_triggers += 1
                    logger.warning(
                        "Camera frozen frame detected (%d identical frames, %.1fs); reconnecting.",
                        frozen_count,
                        now_m - frozen_since_mono,
                    )
                    self._release_cap()
                    last_fp = None
                    frozen_since_mono = None
                    frozen_count = 0
                    with self._lock:
                        self._reconnecting = True
                        self._reconnect_reason = "frozen_frame"
                    continue
            else:
                last_fp = fp
                frozen_since_mono = now_m
                frozen_count = 1

            consecutive_fails = 0
            self.frames_captured += 1
            with self._lock:
                if self._force_reconnect_event.is_set():
                    continue
                self._latest_frame = frame
                self._seq += 1
                self._reconnecting = False
                self._reconnect_reason = ""

        self._release_cap()

    def stop(self, timeout=2.0):
        self._stop_event.set()
        if self._thread is not None and self._thread.is_alive():
            self._thread.join(timeout=timeout)
        self._release_cap()


def download_model_safely(url, filepath):
    if os.path.exists(filepath) and os.path.getsize(filepath) > 1024:
        return True
    print(f"[MODEL] Downloading {os.path.basename(filepath)}...")
    os.makedirs(os.path.dirname(filepath), exist_ok=True)
    tmp_path = None
    try:
        resp = requests.get(url, allow_redirects=True, timeout=20, stream=True)
        resp.raise_for_status()
        fd, tmp_path = tempfile.mkstemp(dir=os.path.dirname(filepath), prefix=".dl_")
        total_bytes = 0
        with os.fdopen(fd, "wb") as tmp_f:
            for chunk in resp.iter_content(chunk_size=65536):
                if chunk:
                    tmp_f.write(chunk)
                    total_bytes += len(chunk)
        if total_bytes < 1024:
            raise ValueError(f"Downloaded file too small ({total_bytes} bytes).")
        os.replace(tmp_path, filepath)
        return True
    except Exception as exc:
        print(f"[MODEL ERROR] Failed downloading {os.path.basename(filepath)}: {exc}")
        if tmp_path and os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except OSError:
                pass
        return False


def validate_rf_bundle(model_data):
    if not isinstance(model_data, dict) or "model" not in model_data or "scaler" not in model_data:
        raise ValueError("Invalid posture model bundle: missing 'model' or 'scaler'.")
    rf_model = model_data["model"]
    scaler = model_data["scaler"]
    if not hasattr(rf_model, "predict_proba") or not hasattr(scaler, "transform"):
        raise ValueError("Invalid posture model bundle: missing required methods.")
    n_in = getattr(scaler, "n_features_in_", None)
    if n_in is not None and int(n_in) != 14:
        raise ValueError(f"Scaler expects {n_in} features, expected 14.")
    return rf_model, scaler


class FastPostureScaler:
    """Zero-allocation StandardScaler wrapper guaranteeing exact numerical parity with sklearn."""

    def __init__(self, scaler):
        self._scaler = scaler
        mean_ = getattr(scaler, "mean_", None)
        scale_ = getattr(scaler, "scale_", None)
        if mean_ is not None and scale_ is not None and len(mean_) == len(scale_):
            self._mean = np.asarray(mean_, dtype=np.float64)
            self._scale = np.asarray(scale_, dtype=np.float64)
            self._buf = np.empty((1, len(self._mean)), dtype=np.float64)
            self._fast = bool(np.all(self._scale != 0.0))
        else:
            self._fast = False
            self._buf = None

    def transform_into_row(self, features):
        if self._fast:
            buf = self._buf
            mean_ = self._mean
            scale_ = self._scale
            for i in range(len(mean_)):
                buf[0, i] = (features[i] - mean_[i]) / scale_[i]
            return buf
        return self._scaler.transform([features])


def fit_aspect_preserving(frame, target_w=CAM_W, target_h=CAM_H, bg_bgr=(15, 19, 24), out_buf=None):
    """Fits camera frame into target_w x target_h without stretching; returns (img, x_off, y_off, fit_w, fit_h)."""
    src_h, src_w = frame.shape[:2]
    if src_w == target_w and src_h == target_h:
        return frame, 0, 0, target_w, target_h
    scale = min(target_w / max(1, src_w), target_h / max(1, src_h))
    fit_w = max(1, int(round(src_w * scale)))
    fit_h = max(1, int(round(src_h * scale)))
    interp = cv2.INTER_AREA if scale < 1.0 else cv2.INTER_LINEAR
    resized = cv2.resize(frame, (fit_w, fit_h), interpolation=interp)
    out = out_buf if (out_buf is not None and out_buf.shape == (target_h, target_w, 3)) else np.empty((target_h, target_w, 3), dtype=np.uint8)
    out[:] = bg_bgr
    x_off = (target_w - fit_w) // 2
    y_off = (target_h - fit_h) // 2
    out[y_off : y_off + fit_h, x_off : x_off + fit_w] = resized
    return out, x_off, y_off, fit_w, fit_h


def _is_finite_xy(pt):
    return math.isfinite(pt.x) and math.isfinite(pt.y)


def calculate_geometric_features(lm_list):
    """Zero-allocation scalar feature extractor matching original NumPy math identically."""
    p0, p1, p2, p11, p12 = lm_list[0], lm_list[1], lm_list[2], lm_list[11], lm_list[12]
    nx, ny = float(p0.x), float(p0.y)
    slx, sly = float(p11.x), float(p11.y)
    srx, sry = float(p12.x), float(p12.y)
    dx = srx - slx
    dy = sry - sly
    shoulder_width = math.hypot(dx, dy)
    mid_x = (slx + srx) * 0.5
    mid_y = (sly + sry) * 0.5
    neck_length = math.hypot(nx - mid_x, ny - mid_y)
    slouch_ratio = neck_length / (shoulder_width + 1e-6)
    shoulder_tilt_angle = math.degrees(math.atan2(dy, dx))
    return (
        shoulder_width,
        neck_length,
        slouch_ratio,
        shoulder_tilt_angle,
        nx,
        ny,
        float(p1.x),
        float(p1.y),
        float(p2.x),
        float(p2.y),
        slx,
        sly,
        srx,
        sry,
    )


def apply_spine_ratio_safeguard(raw_prediction, slouch_ratio):
    """Deterministic safeguard preventing false Slouching when neck-to-shoulder ratio > 0.42."""
    if raw_prediction == "Slouching" and math.isfinite(slouch_ratio) and slouch_ratio > 0.42:
        return "Good Posture"
    return raw_prediction


def calculate_ear(face_landmarks_list, w, h):
    """Zero-allocation scalar Eye Aspect Ratio matching original NumPy math identically."""
    fw, fh = float(w), float(h)

    def eye_ratio(i0, i1, i2, i3, i4, i5):
        p0, p1, p2 = face_landmarks_list[i0], face_landmarks_list[i1], face_landmarks_list[i2]
        p3, p4, p5 = face_landmarks_list[i3], face_landmarks_list[i4], face_landmarks_list[i5]
        v1 = math.hypot((p1.x - p5.x) * fw, (p1.y - p5.y) * fh)
        v2 = math.hypot((p2.x - p4.x) * fw, (p2.y - p4.y) * fh)
        horz = math.hypot((p0.x - p3.x) * fw, (p0.y - p3.y) * fh)
        return (v1 + v2) / (2.0 * horz + 1e-6)

    left_ear = eye_ratio(33, 160, 158, 133, 153, 144)
    right_ear = eye_ratio(362, 385, 387, 263, 373, 380)
    return (left_ear + right_ear) * 0.5


def resolve_final_state(prediction_history, phone_accumulated, drowsy_accumulated, slouch_accumulated, phone_delay, drowsy_delay, slouch_delay):
    """Resolves final posture/distraction state preserving exact priority ordering."""
    if len(prediction_history) > 0:
        if prediction_history.count("Not At Desk") > 5:
            return "Not At Desk"
        if phone_accumulated >= phone_delay:
            return "Phone Distraction"
        if drowsy_accumulated >= drowsy_delay:
            return "Drowsy / Sleeping"
        if slouch_accumulated >= slouch_delay:
            return "Slouching"
    return "Good Posture"


def compute_focus_score(slouch_accumulated, phone_accumulated, drowsy_accumulated):
    """Computes clamped 0..100 Focus score matching firmware/HUD penalty formula."""
    penalty = int((slouch_accumulated * 2) + (phone_accumulated * 3) + (drowsy_accumulated * 5))
    return max(0, min(100, 100 - penalty))


class DemandGate:
    """Hysteresis gate for skipping secondary detectors (Face/Phone) safely when paused or away."""

    def __init__(
        self,
        absent_enter_sec=2.0,
        absent_min_history=6,
        present_exit_frames=2,
        present_exit_sec=0.15,
    ):
        self.absent_enter_sec = float(absent_enter_sec)
        self.absent_min_history = int(absent_min_history)
        self.present_exit_frames = max(1, int(present_exit_frames))
        self.present_exit_sec = float(present_exit_sec)
        self._gated = False
        self._absent_since_mono = None
        self._present_since_mono = None
        self._present_streak = 0

    @property
    def is_gated(self):
        return self._gated

    def update(self, paused, pose_present, not_at_desk_count, now_mono):
        """Returns True when secondary detectors (FaceLandmarker/EfficientDet) should run."""
        if paused:
            self._gated = True
            self._absent_since_mono = None
            self._present_since_mono = None
            self._present_streak = 0
            return False

        if pose_present:
            self._absent_since_mono = None
            self._present_streak += 1
            if self._present_since_mono is None:
                self._present_since_mono = now_mono
            if self._gated:
                if (
                    self._present_streak >= self.present_exit_frames
                    and (now_mono - self._present_since_mono) >= self.present_exit_sec
                ):
                    self._gated = False
        else:
            self._present_streak = 0
            self._present_since_mono = None
            if self._absent_since_mono is None:
                self._absent_since_mono = now_mono
            if not self._gated:
                if (
                    not_at_desk_count >= self.absent_min_history
                    and (now_mono - self._absent_since_mono) >= self.absent_enter_sec
                ):
                    self._gated = True

        return not self._gated


# ==========================================
# --- 6. COMPACT HUD RENDERER ---
# ==========================================
HUD_FONT = cv2.FONT_HERSHEY_SIMPLEX
HUD_AA = cv2.LINE_AA


def _hex_to_bgr(hex_str):
    h = hex_str.lstrip("#")
    return tuple(int(h[i : i + 2], 16) for i in (4, 2, 0))


TOKENS = {
    "bg": _hex_to_bgr("0F1318"),
    "card": _hex_to_bgr("171C23"),
    "hi": _hex_to_bgr("222A35"),
    "line": _hex_to_bgr("2B3440"),
    "text": _hex_to_bgr("E8EDF3"),
    "mute": _hex_to_bgr("8B98A8"),
    "acc": _hex_to_bgr("38BDF8"),
    "ok": _hex_to_bgr("34D399"),
    "warn": _hex_to_bgr("FBBF24"),
    "bad": _hex_to_bgr("F87171"),
    "off": _hex_to_bgr("3B4552"),
}

STATE_COLORS = {
    "Good Posture": TOKENS["ok"],
    "Slouching": TOKENS["warn"],
    "Phone Distraction": TOKENS["bad"],
    "Drowsy / Sleeping": TOKENS["bad"],
    "Not At Desk": TOKENS["mute"],
    "Paused": TOKENS["mute"],
    "Camera Reconnecting": TOKENS["warn"],
}

POSE_EDGES = ((11, 12), (11, 13), (13, 15), (12, 14), (14, 16), (0, 11), (0, 12))


def _mix_bgr(c1, c2, alpha):
    return tuple(int(c1[i] * alpha + c2[i] * (1.0 - alpha)) for i in range(3))


def _draw_round_rect(img, x1, y1, x2, y2, radius, color, thickness=-1):
    x1, y1, x2, y2 = int(x1), int(y1), int(x2), int(y2)
    r = max(1, min(int(radius), max(1, (x2 - x1) // 2), max(1, (y2 - y1) // 2)))
    if x2 <= x1 + 2 or y2 <= y1 + 2:
        return
    if thickness < 0:
        cv2.rectangle(img, (x1 + r, y1), (x2 - r, y2), color, -1)
        cv2.rectangle(img, (x1, y1 + r), (x2, y2 - r), color, -1)
        for cx, cy in ((x1 + r, y1 + r), (x2 - r, y1 + r), (x1 + r, y2 - r), (x2 - r, y2 - r)):
            cv2.circle(img, (cx, cy), r, color, -1, HUD_AA)
    else:
        cv2.line(img, (x1 + r, y1), (x2 - r, y1), color, thickness, HUD_AA)
        cv2.line(img, (x1 + r, y2), (x2 - r, y2), color, thickness, HUD_AA)
        cv2.line(img, (x1, y1 + r), (x1, y2 - r), color, thickness, HUD_AA)
        cv2.line(img, (x2, y1 + r), (x2, y2 - r), color, thickness, HUD_AA)
        for cx, cy, ang in ((x1 + r, y1 + r, 180), (x2 - r, y1 + r, 270), (x2 - r, y2 - r, 0), (x1 + r, y2 - r, 90)):
            cv2.ellipse(img, (cx, cy), (r, r), ang, 0, 90, color, thickness, HUD_AA)


def _put_label(img, text, x, y, scale=0.42, color=None, thick=1, right=False):
    if color is None:
        color = TOKENS["text"]
    px, py = int(x), int(y)
    if right:
        tw = cv2.getTextSize(text, HUD_FONT, scale, thick)[0][0]
        px -= tw
    cv2.putText(img, text, (px, py), HUD_FONT, scale, color, thick, HUD_AA)


def _draw_pill_chip(img, x, y, text, accent_color, scale=0.48):
    tw = cv2.getTextSize(text, HUD_FONT, scale, 1)[0][0]
    w = tw + 38
    h = 28
    x = max(8, min(CAM_W - w - 8, int(x)))
    y = max(8, min(CAM_H - h - 8, int(y)))
    _draw_round_rect(img, x, y, x + w - 1, y + h - 1, 14, TOKENS["bg"], -1)
    _draw_round_rect(img, x, y, x + w - 1, y + h - 1, 14, accent_color, 1)
    cv2.circle(img, (x + 14, y + 14), 4, accent_color, -1, HUD_AA)
    _put_label(img, text, x + 24, y + 19, scale=scale, color=TOKENS["text"], thick=1)


def _render_loading_frame(canvas, message):
    canvas[:] = TOKENS["bg"]
    _put_label(canvas, "DESK", CANVAS_W // 2 - 58, CAM_H // 2 - 18, scale=0.95, color=TOKENS["text"], thick=2)
    _put_label(canvas, "BOT", CANVAS_W // 2 + 24, CAM_H // 2 - 18, scale=0.95, color=TOKENS["acc"], thick=2)
    (tw, _), _ = cv2.getTextSize(message, HUD_FONT, 0.48, 1)
    _put_label(canvas, message, (CANVAS_W - tw) // 2, CAM_H // 2 + 22, scale=0.48, color=TOKENS["mute"], thick=1)
    cv2.imshow(WINDOW_TITLE, canvas)
    cv2.waitKey(1)


class DeskBotHudRenderer:
    """Compact 860x540 companion HUD with selectable BALANCED / ECO_BG mode."""

    def __init__(self):
        self.start_monotonic = time.monotonic()
        self.sidebar_base = np.empty((CAM_H, SB_W, 3), dtype=np.uint8)
        self.sidebar_base[:] = TOKENS["bg"]
        cv2.line(self.sidebar_base, (0, 0), (0, CAM_H), TOKENS["line"], 1)
        _put_label(self.sidebar_base, "DESK", 14, 26, scale=0.52, color=TOKENS["text"], thick=2)
        _put_label(self.sidebar_base, "BOT", 66, 26, scale=0.52, color=TOKENS["acc"], thick=2)

    def _draw_skeleton(self, canvas, smoothed_landmarks, line_color):
        for p1, p2 in POSE_EDGES:
            if p1 in smoothed_landmarks and p2 in smoothed_landmarks:
                pt1 = (int(smoothed_landmarks[p1][0]), int(smoothed_landmarks[p1][1]))
                pt2 = (int(smoothed_landmarks[p2][0]), int(smoothed_landmarks[p2][1]))
                cv2.line(canvas, pt1, pt2, line_color, 2, HUD_AA)
        for pt in smoothed_landmarks.values():
            px, py = int(pt[0]), int(pt[1])
            cv2.circle(canvas, (px, py), 4, line_color, 1, HUD_AA)
            cv2.circle(canvas, (px, py), 2, TOKENS["text"], -1, HUD_AA)

    def _draw_phone_bbox(self, canvas, bbox_xywh, conf=None):
        x, y, w, h = [int(v) for v in bbox_xywh]
        arm = max(6, min(16, w // 3, h // 3))
        bad = TOKENS["bad"]
        for cx, cy, dx, dy in ((x, y, 1, 1), (x + w, y, -1, 1), (x, y + h, 1, -1), (x + w, y + h, -1, -1)):
            cv2.line(canvas, (cx, cy), (cx + dx * arm, cy), bad, 2, HUD_AA)
            cv2.line(canvas, (cx, cy), (cx, cy + dy * arm), bad, 2, HUD_AA)
        chip_label = f"PHONE {conf:.0%}" if conf is not None else "PHONE"
        _draw_pill_chip(canvas, x, y - 34, chip_label, bad, scale=0.42)

    def _draw_card(self, canvas, y1, y2, title):
        _draw_round_rect(canvas, SX1, y1, SX2, y2, 10, TOKENS["card"], -1)
        _draw_round_rect(canvas, SX1, y1, SX2, y2, 10, TOKENS["line"], 1)
        _put_label(canvas, title, SX1 + 10, y1 + 16, scale=0.36, color=TOKENS["mute"], thick=1)

    def _draw_meter(self, canvas, y, label, current, maximum, unknown=False):
        x1, x2 = SX1 + 10, SX2 - 10
        denom = max(1.0, float(maximum))
        _put_label(canvas, label, x1, y, scale=0.38, color=TOKENS["mute"], thick=1)
        if unknown:
            _put_label(canvas, "UNK", x2, y, scale=0.38, color=TOKENS["mute"], thick=1, right=True)
            _draw_round_rect(canvas, x1, y + 5, x2, y + 10, 2, TOKENS["hi"], -1)
            return
        ratio = min(max(float(current) / denom, 0.0), 1.0)
        meter_col = TOKENS["ok"] if ratio < 0.50 else (TOKENS["warn"] if ratio < 0.85 else TOKENS["bad"])
        _put_label(canvas, f"{current:.1f}/{int(denom)}s", x2, y, scale=0.38, color=TOKENS["text"], thick=1, right=True)
        _draw_round_rect(canvas, x1, y + 5, x2, y + 10, 2, TOKENS["hi"], -1)
        if ratio > 0.02:
            fill_x2 = x1 + max(5, int((x2 - x1) * ratio))
            _draw_round_rect(canvas, x1, y + 5, fill_x2, y + 10, 2, meter_col, -1)

    def _draw_button(self, canvas, name, label, btn_state="normal", badge_count=None, scale=0.42):
        if btn_state == "normal" and ui_state["hover"] == name:
            btn_state = "hover"
        styles = {
            "normal": (TOKENS["hi"], TOKENS["line"], TOKENS["text"]),
            "hover": (_mix_bgr(TOKENS["acc"], TOKENS["hi"], 0.15), TOKENS["acc"], TOKENS["text"]),
            "active": (_mix_bgr(TOKENS["acc"], TOKENS["card"], 0.25), TOKENS["acc"], TOKENS["acc"]),
            "eco": (_mix_bgr(TOKENS["ok"], TOKENS["card"], 0.22), TOKENS["ok"], TOKENS["ok"]),
            "alert": (_mix_bgr(TOKENS["bad"], TOKENS["card"], 0.25), TOKENS["bad"], TOKENS["bad"]),
            "disabled": (TOKENS["card"], TOKENS["off"], TOKENS["off"]),
        }
        fill, border, tcol = styles.get(btn_state, styles["normal"])
        x1, y1, x2, y2 = SIDEBAR_BUTTONS[name]
        _draw_round_rect(canvas, x1, y1, x2, y2, 10, fill, -1)
        _draw_round_rect(canvas, x1, y1, x2, y2, 10, border, 1)
        (tw, th), _ = cv2.getTextSize(label, HUD_FONT, scale, 1)
        tx = x1 + ((x2 - x1 - tw) // 2)
        ty = y1 + ((y2 - y1 + th) // 2)
        _put_label(canvas, label, tx, ty, scale=scale, color=tcol, thick=1)
        if badge_count:
            cv2.circle(canvas, (x2 - 10, y1 + 10), 8, TOKENS["acc"], -1, HUD_AA)
            _put_label(canvas, str(badge_count), x2 - 13, y1 + 13, scale=0.35, color=TOKENS["bg"], thick=1)

    def render(self, canvas, ctx):
        st = ctx["final_state"]
        st_col = STATE_COLORS.get(st, TOKENS["mute"])
        aws = ctx["aws_connected"]
        bg_mode = ctx["bg_mode"]

        cv2.rectangle(canvas, (0, 0), (CAM_W - 1, 3), st_col, -1)
        _draw_pill_chip(canvas, 14, 14, st.upper(), st_col, scale=0.46)

        if ctx.get("cam_reconnecting"):
            reason = str(ctx.get("cam_reconnect_reason", "")).upper().replace("_", " ").strip()
            msg = f"CAMERA LOST ({reason}) - RECONNECTING..." if reason else "CAMERA RECONNECTING..."
            (tw, _), _ = cv2.getTextSize(msg, HUD_FONT, 0.50, 1)
            _put_label(canvas, msg, (CAM_W - tw) // 2, CAM_H // 2, scale=0.50, color=TOKENS["warn"], thick=1)

        if smoothed_landmarks := ctx.get("smoothed_landmarks"):
            self._draw_skeleton(canvas, smoothed_landmarks, st_col if st != "Good Posture" else TOKENS["acc"])
        if smoothed_bbox := ctx.get("smoothed_bbox"):
            self._draw_phone_bbox(canvas, smoothed_bbox, ctx.get("bbox_conf"))

        now_m = time.monotonic()
        toast_text, toast_color = _get_active_toast(now_m)
        if toast_text:
            toast_w = cv2.getTextSize(toast_text, HUD_FONT, 0.44, 1)[0][0] + 38
            _draw_pill_chip(canvas, (CAM_W - toast_w) // 2, CAM_H - 42, toast_text, toast_color, scale=0.44)

        if ctx.get("db_error"):
            _draw_pill_chip(canvas, 14, CAM_H - 76, "DB ERROR", TOKENS["bad"], scale=0.40)

        if ui_state["debug"]:
            db_dbg = "ERR" if ctx.get("db_error") else "OK"
            _put_label(
                canvas,
                f"DBG P/A/Q: {ctx['pub_accepted']}/{ctx['pub_acked']}/{ctx['batches_pending']} | COAL: {ctx['coalesced']} | DB:{db_dbg}",
                14,
                CAM_H - 12,
                scale=0.38,
                color=TOKENS["bad"] if ctx.get("db_error") else TOKENS["text"],
                thick=1,
            )

        # Right sidebar (x=640..860)
        canvas[:, CAM_W:CANVAS_W] = self.sidebar_base
        lan_ok, aws_state = compute_link_health(
            aws,
            ctx.get("last_aws_ok_mono", 0.0),
            ctx.get("last_udp_ok_mono", 0.0),
            now_m,
        )
        aws_dot_col = TOKENS["ok"] if aws_state == "LIVE" else (TOKENS["warn"] if aws_state == "WAIT" else TOKENS["off"])
        lan_dot_col = TOKENS["ok"] if lan_ok else TOKENS["off"]
        cv2.circle(canvas, (SX2 - 4, 21), 4, aws_dot_col, -1, HUD_AA)
        _put_label(canvas, "AWS", SX2 - 12, 25, scale=0.33, color=TOKENS["mute"], thick=1, right=True)
        cv2.circle(canvas, (SX2 - 46, 21), 4, lan_dot_col, -1, HUD_AA)
        _put_label(canvas, "LAN", SX2 - 54, 25, scale=0.33, color=TOKENS["mute"], thick=1, right=True)

        focus_val = int(ctx["focus"])
        focus_col = TOKENS["ok"] if focus_val >= 70 else (TOKENS["warn"] if focus_val >= 40 else TOKENS["bad"])
        self._draw_card(canvas, 44, 128, "FOCUS")
        _put_label(canvas, str(focus_val), SX1 + 12, 92, scale=1.55, color=focus_col, thick=2)
        _put_label(canvas, "/100", SX2 - 10, 92, scale=0.40, color=TOKENS["mute"], thick=1, right=True)
        _put_label(canvas, st, SX1 + 12, 116, scale=0.44, color=st_col, thick=1)

        self._draw_card(canvas, 136, 232, "PENALTY TIMERS")
        self._draw_meter(canvas, 168, "SLOUCH", ctx["slouch_acc"], ctx["slouch_delay"])
        self._draw_meter(canvas, 192, "DROWSY", ctx["drowsy_acc"], ctx["drowsy_delay"], unknown=ctx.get("face_status") == "UNKNOWN")
        self._draw_meter(canvas, 216, "PHONE", ctx["phone_acc"], ctx["phone_delay"], unknown=ctx.get("phone_status") == "UNKNOWN")

        self._draw_card(canvas, 240, 344, "SYSTEM")
        uptime_min = int((now_m - self.start_monotonic) // 60)
        fps_capped = min(MAX_DISPLAY_FPS, float(ctx["fps"]))
        uplink_text = (
            "LAN+AWS" if (lan_ok and aws_state == "LIVE")
            else ("LAN+WAIT" if (lan_ok and aws_state == "WAIT")
                  else ("LAN ONLY" if lan_ok
                        else ("AWS ONLY" if aws_state == "LIVE"
                              else ("AWS WAIT" if aws_state == "WAIT" else "OFFLINE"))))
        )
        uplink_col = TOKENS["ok"] if (lan_ok or aws_state == "LIVE") else (TOKENS["warn"] if aws_state == "WAIT" else TOKENS["bad"])
        sys_rows = (
            ("MODE", "ECO BG" if bg_mode == "ECO_BG" else "BALANCED", TOKENS["ok"] if bg_mode == "ECO_BG" else TOKENS["acc"]),
            ("SPINE", f"{ctx['slouch_ratio']:.2f}", TOKENS["ok"] if ctx["slouch_ratio"] > 0.42 else TOKENS["bad"]),
            ("UPLINK", uplink_text, uplink_col),
            ("FPS/UP", f"{fps_capped:.0f} / {uptime_min}m", TOKENS["text"]),
        )
        for idx, (k, v, vc) in enumerate(sys_rows):
            ry = 272 + idx * 18
            _put_label(canvas, k, SX1 + 10, ry, scale=0.37, color=TOKENS["mute"], thick=1)
            _put_label(canvas, v, SX2 - 10, ry, scale=0.40, color=vc, thick=1, right=True)

        paused = ctx["paused"]
        self._draw_button(canvas, "PAUSE", "RESUME AI" if paused else "PAUSE AI", "active" if paused else "normal", scale=0.44)
        syncing = ctx["in_flight_batches"] > 0
        sync_st = "active" if syncing else ("normal" if aws else "disabled")
        self._draw_button(canvas, "SYNC", "SYNCING" if syncing else "SYNC", sync_st, badge_count=ctx["batches_pending"] or None, scale=0.39)
        self._draw_button(canvas, "MODE", "ECO BG" if bg_mode == "ECO_BG" else "MODE", "eco" if bg_mode == "ECO_BG" else "normal", scale=0.39)
        self._draw_button(canvas, "SETTING", "DELAYS", "normal", scale=0.39)

        armed = (now_m - ui_state["exit_armed_mono"]) < 3.0
        self._draw_button(canvas, "EXIT", "AGAIN?" if armed else "EXIT", "alert" if armed else "normal", scale=0.39)

        _put_label(canvas, "[P] Pause [M] Mode [D] Dbg", SX1 + 2, 518, scale=0.34, color=TOKENS["mute"], thick=1)


# ==========================================
# --- 7. MAIN ENGINE LOOP ---
# ==========================================
def main():
    instance_guard = SingleInstanceGuard()
    if not instance_guard.acquire():
        print("[HUD] Another DeskBot HUD instance is already running. Exiting safely.")
        return

    _init_runtime_resources()

    def _sigint_handler(signum, frame):
        state["running"] = False

    try:
        signal.signal(signal.SIGINT, _sigint_handler)
    except Exception:
        pass

    canvas = np.empty((CAM_H, CANVAS_W, 3), dtype=np.uint8)
    fit_buf = np.empty((CAM_H, CAM_W, 3), dtype=np.uint8)
    rgb_buf = np.empty((CAM_H, CAM_W, 3), dtype=np.uint8)
    last_cam_panel = np.full((CAM_H, CAM_W, 3), TOKENS["bg"], dtype=np.uint8)

    cv2.namedWindow(WINDOW_TITLE)
    cv2.setMouseCallback(WINDOW_TITLE, mouse_click)
    _render_loading_frame(canvas, "LOADING AI MODELS...")

    pose_task_path = os.path.join(MODELS_DIR, "pose_landmarker_lite.task")
    obj_tflite_path = os.path.join(BASE_DIR, "efficientdet_lite0.tflite")
    face_task_path = os.path.join(BASE_DIR, "face_landmarker.task")
    rf_pkl_path = os.path.join(MODELS_DIR, "posture_model_v3.pkl")

    download_model_safely(
        "https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_lite/float16/1/pose_landmarker_lite.task",
        pose_task_path,
    )
    download_model_safely(
        "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite",
        obj_tflite_path,
    )
    download_model_safely(
        "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task",
        face_task_path,
    )

    if not os.path.exists(rf_pkl_path):
        messagebox.showerror("Missing Model", f"Required model file not found:\n{rf_pkl_path}", parent=root)
        return

    _render_loading_frame(canvas, "LOADING POSTURE CLASSIFIER...")
    try:
        model_data = joblib.load(rf_pkl_path)
        rf_model, scaler = validate_rf_bundle(model_data)
        fast_scaler = FastPostureScaler(scaler)
    except Exception as exc:
        messagebox.showerror("Model Load Error", f"Failed to validate posture model:\n{exc}", parent=root)
        return

    BaseOptions = mp.tasks.BaseOptions
    VisionRunningMode = mp.tasks.vision.RunningMode

    landmarker = None
    object_detector = None
    face_landmarker = None
    capture_worker = None
    aws_thread = None
    hud = DeskBotHudRenderer()

    try:
        _render_loading_frame(canvas, "INITIALIZING VISION PIPELINE...")
        landmarker = mp.tasks.vision.PoseLandmarker.create_from_options(
            mp.tasks.vision.PoseLandmarkerOptions(
                base_options=BaseOptions(model_asset_path=pose_task_path),
                running_mode=VisionRunningMode.VIDEO,
            )
        )
        object_detector = mp.tasks.vision.ObjectDetector.create_from_options(
            mp.tasks.vision.ObjectDetectorOptions(
                base_options=BaseOptions(model_asset_path=obj_tflite_path),
                running_mode=VisionRunningMode.VIDEO,
                max_results=1,
                category_allowlist=["cell phone"],
                score_threshold=0.30,
            )
        )
        face_landmarker = mp.tasks.vision.FaceLandmarker.create_from_options(
            mp.tasks.vision.FaceLandmarkerOptions(
                base_options=BaseOptions(model_asset_path=face_task_path),
                running_mode=VisionRunningMode.VIDEO,
                num_faces=1,
            )
        )

        _render_loading_frame(canvas, "OPENING CAMERA...")
        initial_cap = open_camera_with_fallback(0, CAM_W, CAM_H)
        if initial_cap is None:
            messagebox.showerror("Camera Error", "Unable to open camera (index 0).", parent=root)
            return

        actual_w = int(initial_cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        actual_h = int(initial_cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        print(f"[CAMERA] Capture initialized at {actual_w}x{actual_h} (panel {CAM_W}x{CAM_H}).")
        logger.info("Camera initialized at %dx%d (panel %dx%d).", actual_w, actual_h, CAM_W, CAM_H)

        capture_worker = LatestFrameCapture(0, CAM_W, CAM_H)
        capture_worker.start(initial_cap=initial_cap)

        aws_thread = threading.Thread(target=aws_worker_loop, name="deskbot-aws-worker", daemon=True)
        aws_thread.start()

        phone_accumulated = 0.0
        slouch_accumulated = 0.0
        drowsy_accumulated = 0.0
        current_slouch_ratio = 0.0

        last_mono = time.monotonic()
        last_pose_mono = last_mono
        last_obj_mono = last_mono
        last_face_mono = last_mono
        last_mp_ts_ms = int(last_mono * 1000)

        prediction_history = deque(maxlen=15)
        demand_gate = DemandGate()
        face_status = "UNKNOWN"
        phone_status = "UNKNOWN"
        last_logged_state = ""
        last_frame_seq = -1
        frame_counter = 0
        fps_smooth = 0.0
        live_focus_score = 100
        final_state = "Good Posture"
        bbox_conf = None

        last_published_state = None
        last_published_score = -1
        last_cloud_publish_mono = 0.0
        last_udp_broadcast_mono = 0.0

        smoothed_landmarks = {}
        smoothed_bbox = None
        target_landmarks = None
        target_bbox = None
        x_off = y_off = 0
        fit_w, fit_h = CAM_W, CAM_H

        print(f"[HUD] Starting DeskBot HUD v{HUD_VERSION} (Mode: BALANCED)...")
        logger.info("DeskBot HUD v%s started (Mode: BALANCED).", HUD_VERSION)

        while state["running"]:
            loop_start_mono = time.monotonic()
            flush_acked_rows_on_main_thread()

            raw_frame, frame_seq, cam_reconnecting = capture_worker.get_latest(last_frame_seq)
            got_new_frame = raw_frame is not None
            if got_new_frame:
                last_frame_seq = frame_seq

            now_mono = time.monotonic()
            raw_gap = now_mono - last_mono
            if raw_gap > 5.0:
                logger.warning("System sleep/resume gap detected (%.1fs); requesting camera reopen.", raw_gap)
                capture_worker.request_reconnect("system_resume")
                last_pose_mono = now_mono
                last_obj_mono = now_mono
                last_face_mono = now_mono
            delta_time = min(0.5, max(1e-3, raw_gap))
            last_mono = now_mono

            if got_new_frame:
                inst_fps = min(MAX_DISPLAY_FPS, 1.0 / delta_time)
                fps_smooth = fps_smooth * 0.85 + inst_fps * 0.15 if fps_smooth > 0 else inst_fps
                frame_counter += 1

            is_eco = state["bg_mode"] == "ECO_BG"
            infer_stride = 5 if is_eco else 3

            if cam_reconnecting:
                final_state = "Camera Reconnecting"
                last_cam_panel[:] = TOKENS["bg"]
                target_landmarks = None
                target_bbox = None
                bbox_conf = None
                drowsy_accumulated = 0.0
                phone_accumulated = 0.0
                face_status = "UNKNOWN"
                phone_status = "UNKNOWN"
                last_pose_mono = now_mono
                last_obj_mono = now_mono
                last_face_mono = now_mono
            elif state["paused"]:
                if got_new_frame:
                    flipped = cv2.flip(raw_frame, 1)
                    cam_panel, x_off, y_off, fit_w, fit_h = fit_aspect_preserving(
                        flipped, CAM_W, CAM_H, TOKENS["bg"], out_buf=fit_buf
                    )
                    np.copyto(last_cam_panel, cam_panel)
                demand_gate.update(True, False, prediction_history.count("Not At Desk"), now_mono)
                final_state = "Paused"
                drowsy_accumulated = 0.0
                phone_accumulated = 0.0
                target_bbox = None
                bbox_conf = None
                face_status = "UNKNOWN"
                phone_status = "UNKNOWN"
                last_pose_mono = now_mono
                last_obj_mono = now_mono
                last_face_mono = now_mono
            else:
                if got_new_frame:
                    flipped = cv2.flip(raw_frame, 1)
                    cam_panel, x_off, y_off, fit_w, fit_h = fit_aspect_preserving(
                        flipped, CAM_W, CAM_H, TOKENS["bg"], out_buf=fit_buf
                    )
                    np.copyto(last_cam_panel, cam_panel)

                    if frame_counter % infer_stride == 0:
                        mp_ts_ms = max(last_mp_ts_ms + 1, int(now_mono * 1000))
                        last_mp_ts_ms = mp_ts_ms
                        pose_dt = min(0.5, max(1e-4, now_mono - last_pose_mono))
                        obj_dt = min(0.5, max(1e-4, now_mono - last_obj_mono))
                        face_dt = min(0.5, max(1e-4, now_mono - last_face_mono))

                        if cam_panel.shape[0] == CAM_H and cam_panel.shape[1] == CAM_W:
                            cv2.cvtColor(cam_panel, cv2.COLOR_BGR2RGB, dst=rgb_buf)
                            mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_buf)
                            ref_w, ref_h = CAM_W, CAM_H
                            use_panel_coords = True
                        else:
                            rgb_tmp = cv2.cvtColor(flipped, cv2.COLOR_BGR2RGB)
                            mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_tmp)
                            ref_h, ref_w = flipped.shape[:2]
                            use_panel_coords = False

                        pose_result = landmarker.detect_for_video(mp_image, mp_ts_ms)
                        last_pose_mono = now_mono
                        pose_present = bool(pose_result.pose_landmarks)
                        if pose_present:
                            lm = pose_result.pose_landmarks[0]
                            target_landmarks = lm
                            features = calculate_geometric_features(lm)
                            current_slouch_ratio = features[2]

                            features_scaled = fast_scaler.transform_into_row(features)
                            probs = rf_model.predict_proba(features_scaled)[0]
                            max_index = int(np.argmax(probs))
                            raw_prediction = rf_model.classes_[max_index]
                            raw_prediction = apply_spine_ratio_safeguard(raw_prediction, current_slouch_ratio)

                            prediction_history.append(raw_prediction)
                            if raw_prediction == "Slouching":
                                slouch_accumulated += pose_dt
                            else:
                                slouch_accumulated = max(0.0, slouch_accumulated - pose_dt * 2.0)
                        else:
                            target_landmarks = None
                            prediction_history.append("Not At Desk")
                            slouch_accumulated = 0.0
                            current_slouch_ratio = 0.0

                        run_secondary = demand_gate.update(
                            paused=False,
                            pose_present=pose_present,
                            not_at_desk_count=prediction_history.count("Not At Desk"),
                            now_mono=now_mono,
                        )
                        if run_secondary:
                            obj_result = object_detector.detect_for_video(mp_image, mp_ts_ms)
                            last_obj_mono = now_mono
                            if obj_result.detections:
                                det0 = obj_result.detections[0]
                                bbox = det0.bounding_box
                                if use_panel_coords:
                                    target_bbox = [bbox.origin_x, bbox.origin_y, bbox.width, bbox.height]
                                else:
                                    sx = x_off + (bbox.origin_x / max(1, ref_w)) * fit_w
                                    sy = y_off + (bbox.origin_y / max(1, ref_h)) * fit_h
                                    sw = (bbox.width / max(1, ref_w)) * fit_w
                                    sh = (bbox.height / max(1, ref_h)) * fit_h
                                    target_bbox = [sx, sy, sw, sh]
                                bbox_conf = det0.categories[0].score if det0.categories else None
                                phone_accumulated += obj_dt
                                phone_status = "DETECTED"
                            else:
                                target_bbox = None
                                bbox_conf = None
                                phone_accumulated = max(0.0, phone_accumulated - obj_dt)
                                phone_status = "ACTIVE"

                            face_result = face_landmarker.detect_for_video(mp_image, mp_ts_ms)
                            last_face_mono = now_mono
                            is_drowsy_frame = False
                            if face_result.face_landmarks:
                                if calculate_ear(face_result.face_landmarks[0], ref_w, ref_h) < 0.22:
                                    drowsy_accumulated += face_dt
                                    is_drowsy_frame = True
                                    face_status = "DROWSY"
                                else:
                                    face_status = "ACTIVE"
                            else:
                                face_status = "UNKNOWN"
                            if not is_drowsy_frame:
                                drowsy_accumulated = max(0.0, drowsy_accumulated - face_dt * 2.0)
                        else:
                            target_bbox = None
                            bbox_conf = None
                            smoothed_bbox = None
                            drowsy_accumulated = 0.0
                            phone_accumulated = 0.0
                            face_status = "UNKNOWN"
                            phone_status = "UNKNOWN"
                            last_obj_mono = now_mono
                            last_face_mono = now_mono

                final_state = resolve_final_state(
                    prediction_history,
                    phone_accumulated,
                    drowsy_accumulated,
                    slouch_accumulated,
                    state["phone_delay"],
                    state["drowsy_delay"],
                    state["slouch_delay"],
                )

                if final_state != last_logged_state and final_state != "Not At Desk":
                    record_session_log(state["current_user"], final_state)
                    last_logged_state = final_state

                live_focus_score = compute_focus_score(slouch_accumulated, phone_accumulated, drowsy_accumulated)

                state_changed = final_state != last_published_state
                score_shifted = abs(live_focus_score - last_published_score) >= SCORE_DELTA_THRESHOLD
                heartbeat_due = (now_mono - last_cloud_publish_mono) >= HEARTBEAT_SEC

                telemetry_payload = {"posture": final_state, "focusScore": live_focus_score}
                udp_interval = 3.5 if is_eco else 2.0

                if state_changed or (now_mono - last_udp_broadcast_mono >= udp_interval):
                    broadcast_lan_udp(telemetry_payload)
                    last_udp_broadcast_mono = now_mono

                if state_changed or score_shifted or heartbeat_due:
                    if enqueue_live_publish(AWS_LIVE_TOPIC, telemetry_payload):
                        last_published_state = final_state
                        last_published_score = live_focus_score
                        last_cloud_publish_mono = now_mono

            if target_landmarks and not state["paused"] and not cam_reconnecting:
                for idx in [0, 11, 12, 13, 14, 15, 16]:
                    lm_pt = target_landmarks[idx]
                    if lm_pt.visibility > 0.5:
                        tx = x_off + lm_pt.x * fit_w
                        ty = y_off + lm_pt.y * fit_h
                        if idx not in smoothed_landmarks:
                            smoothed_landmarks[idx] = [float(tx), float(ty)]
                        else:
                            smoothed_landmarks[idx][0] += (tx - smoothed_landmarks[idx][0]) * 0.4
                            smoothed_landmarks[idx][1] += (ty - smoothed_landmarks[idx][1]) * 0.4
                    elif idx in smoothed_landmarks:
                        del smoothed_landmarks[idx]
            else:
                smoothed_landmarks.clear()

            if target_bbox and not state["paused"] and not cam_reconnecting:
                tx, ty, tw, th = target_bbox
                if smoothed_bbox is None:
                    smoothed_bbox = [float(tx), float(ty), float(tw), float(th)]
                else:
                    smoothed_bbox[0] += (tx - smoothed_bbox[0]) * 0.3
                    smoothed_bbox[1] += (ty - smoothed_bbox[1]) * 0.3
                    smoothed_bbox[2] += (tw - smoothed_bbox[2]) * 0.3
                    smoothed_bbox[3] += (th - smoothed_bbox[3]) * 0.3
            else:
                smoothed_bbox = None

            canvas[:, :CAM_W] = last_cam_panel
            hud.render(
                canvas,
                {
                    "operator": state["current_user"],
                    "bg_mode": state["bg_mode"],
                    "final_state": final_state,
                    "focus": live_focus_score,
                    "paused": state["paused"],
                    "cam_reconnecting": cam_reconnecting,
                    "cam_reconnect_reason": capture_worker.get_reconnect_reason() if cam_reconnecting else "",
                    "slouch_delay": state["slouch_delay"],
                    "drowsy_delay": state["drowsy_delay"],
                    "phone_delay": state["phone_delay"],
                    "slouch_acc": slouch_accumulated,
                    "drowsy_acc": drowsy_accumulated,
                    "phone_acc": phone_accumulated,
                    "face_status": face_status,
                    "phone_status": phone_status,
                    "slouch_ratio": current_slouch_ratio,
                    "aws_connected": aws_connected,
                    "last_aws_ok_mono": last_aws_ok_mono,
                    "last_udp_ok_mono": last_udp_ok_mono,
                    "db_error": bool(db_writer is not None and db_writer.has_error),
                    "pub_accepted": publish_accepted,
                    "pub_acked": publish_acked,
                    "batches_pending": historical_batches_pending,
                    "in_flight_batches": in_flight_batch_count,
                    "coalesced": live_updates_coalesced,
                    "fps": fps_smooth,
                    "smoothed_landmarks": smoothed_landmarks,
                    "smoothed_bbox": smoothed_bbox,
                    "bbox_conf": bbox_conf,
                },
            )

            cv2.imshow(WINDOW_TITLE, canvas)
            key = cv2.waitKey(1) & 0xFF
            if key == ord("q"):
                state["running"] = False
                break
            elif key == ord("p"):
                state["paused"] = not state["paused"]
                _set_toast("AI PAUSED" if state["paused"] else "AI RESUMED", (251, 191, 36), 1.5)
            elif key == ord("m"):
                _toggle_bg_mode()
            elif key == ord("d"):
                ui_state["debug"] = not ui_state["debug"]

            if not got_new_frame or state["paused"] or is_eco or cam_reconnecting:
                target_fps = ECO_DISPLAY_FPS if (state["paused"] or is_eco or cam_reconnecting) else 60.0
                min_frame_period = 1.0 / target_fps
                elapsed_loop = time.monotonic() - loop_start_mono
                rem = min_frame_period - elapsed_loop
                if rem > 0.002:
                    time.sleep(min(0.04, rem))

            try:
                if cv2.getWindowProperty(WINDOW_TITLE, cv2.WND_PROP_VISIBLE) < 1:
                    state["running"] = False
                    break
            except Exception:
                state["running"] = False
                break

    finally:
        state["running"] = False
        if capture_worker is not None:
            capture_worker.stop(timeout=2.0)
        if db_writer is not None:
            db_writer.stop(timeout=2.0)
        if aws_thread is not None and aws_thread.is_alive():
            aws_thread.join(timeout=3.0)
        try:
            if mqtt_configured and mqtt_client is not None:
                mqtt_client.disconnect()
        except Exception:
            pass
        for task_obj in (landmarker, object_detector, face_landmarker):
            if task_obj is not None:
                try:
                    task_obj.close()
                except Exception:
                    pass
        if udp_sock is not None:
            try:
                udp_sock.close()
            except Exception:
                pass
        try:
            cv2.destroyAllWindows()
        except Exception:
            pass
        if db_conn is not None:
            try:
                with db_lock:
                    db_conn.close()
            except Exception:
                pass
        if root is not None:
            try:
                root.destroy()
            except Exception:
                pass
        instance_guard.release()
        logger.info("DeskBot HUD shutdown complete.")


if __name__ == "__main__":
    main()
