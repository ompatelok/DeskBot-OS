import os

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
from datetime import datetime
from tkinter import simpledialog, messagebox
from collections import deque
from matplotlib.gridspec import GridSpec
import matplotlib.pyplot as plt
import requests
from AWSIoTPythonSDK.MQTTLib import AWSIoTMQTTClient


# ==========================================
# --- 0. DYNAMIC PATHS & CLOUD CONFIG ---
# ==========================================
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
CERTS_DIR = os.path.join(BASE_DIR, "certs")
MODELS_DIR = os.path.join(BASE_DIR, "models")
CONFIG_FILE = os.path.join(BASE_DIR, "deskbot_config.json")
DB_PATH = os.path.join(BASE_DIR, "deskbot_local.db")
WINDOW_TITLE = "DeskBot HUD v3.8"

CAM_W, CAM_H, SB_W = 640, 540, 220
CANVAS_W = CAM_W + SB_W
SX1, SX2 = CAM_W + 12, CANVAS_W - 12
HIT_SLOP = 3
MAX_DISPLAY_FPS = 120.0

DEFAULT_CONFIG = {
    "version": "3.8.0-CompactHUD",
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
    delays = cfg.get("ai_delays", {})
    for key, fallback in (("slouch_delay", 5), ("drowsy_delay", 3), ("phone_delay", 10)):
        val = delays.get(key, fallback)
        try:
            ival = int(val)
        except (TypeError, ValueError):
            ival = fallback
        delays[key] = max(1, ival)
    cfg["ai_delays"] = delays


def load_or_create_config():
    os.makedirs(CERTS_DIR, exist_ok=True)
    os.makedirs(MODELS_DIR, exist_ok=True)

    if not os.path.exists(CONFIG_FILE):
        cfg = json.loads(json.dumps(DEFAULT_CONFIG))
        _sanitize_delays(cfg)
        with open(CONFIG_FILE, "w", encoding="utf-8") as f:
            json.dump(cfg, f, indent=4)
        return cfg

    try:
        with open(CONFIG_FILE, "r", encoding="utf-8") as f:
            cfg = json.load(f)
        if not isinstance(cfg, dict):
            cfg = json.loads(json.dumps(DEFAULT_CONFIG))
    except Exception as exc:
        print(f"[CONFIG WARNING] Failed reading config ({exc}). Using safe defaults.")
        cfg = json.loads(json.dumps(DEFAULT_CONFIG))

    changed = _deep_merge_defaults(cfg, DEFAULT_CONFIG)
    old_delays = dict(cfg.get("ai_delays", {}))
    _sanitize_delays(cfg)
    if cfg["ai_delays"] != old_delays:
        changed = True

    if changed:
        with open(CONFIG_FILE, "w", encoding="utf-8") as f:
            json.dump(cfg, f, indent=4)
    return cfg


app_config = load_or_create_config()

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
        with open(CONFIG_FILE, "w", encoding="utf-8") as f:
            json.dump(app_config, f, indent=4)
        print("[SETUP] AWS Endpoint saved permanently!")
    else:
        print("[WARNING] No endpoint provided. Running in Local LAN Offline Mode.")


# ==========================================
# --- 1. SETTINGS & STATE ---
# ==========================================
state = {
    "current_user": "Om Kasvala",
    "slouch_delay": app_config["ai_delays"]["slouch_delay"],
    "drowsy_delay": app_config["ai_delays"]["drowsy_delay"],
    "phone_delay": app_config["ai_delays"]["phone_delay"],
    "paused": False,
    "running": True,
}

# Compact sidebar button layout (x: SX1..SX2 = 652..848)
SIDEBAR_BUTTONS = {
    "PAUSE": (SX1, 356, SX2, 396),
    "SYNC": (SX1, 404, SX1 + 94, 442),
    "REPORT": (SX1 + 102, 404, SX2, 442),
    "SETTING": (SX1, 450, SX1 + 94, 488),
    "EXIT": (SX1 + 102, 450, SX2, 488),
}


# ==========================================
# --- 2. LOCAL DATABASE ---
# ==========================================
def init_db():
    conn = sqlite3.connect(DB_PATH, timeout=5.0)
    cursor = conn.cursor()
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
    conn.commit()
    return conn


db_conn = init_db()
db_lock = threading.Lock()
acked_row_ids_queue = queue.Queue()
in_flight_batch_count = 0


def record_session_log(user_name, ai_state):
    with db_lock:
        cur = db_conn.cursor()
        cur.execute(
            "INSERT INTO session_logs (user, ai_state, synced_to_cloud) VALUES (?, ?, 0)",
            (user_name, ai_state),
        )
        db_conn.commit()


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

    if ids_to_mark:
        with db_lock:
            cur = db_conn.cursor()
            cur.executemany("UPDATE session_logs SET synced_to_cloud = 1 WHERE id = ?", ids_to_mark)
            db_conn.commit()


# ==========================================
# --- 3. ANALYTICS ENGINE (MAIN THREAD) ---
# ==========================================
def format_time(seconds):
    seconds = max(0.0, float(seconds))
    if seconds < 3600:
        return f"{int(seconds // 60)}m {int(seconds % 60)}s"
    hours = int(seconds // 3600)
    minutes = int((seconds % 3600) // 60)
    return f"{hours}h {minutes}m"


def generate_report(user_name, time_range):
    """Renders Matplotlib analytics non-blockingly on main thread."""
    print(f"Generating {time_range} local report...")
    if time_range == "Daily":
        query_modifier = "date('now', 'localtime')"
        title_text = "Daily"
    elif time_range == "Weekly":
        query_modifier = "datetime('now', '-7 days', 'localtime')"
        title_text = "7-Day Weekly"
    elif time_range == "Monthly":
        query_modifier = "datetime('now', '-30 days', 'localtime')"
        title_text = "30-Day Monthly"
    else:
        return

    with db_lock:
        cursor = db_conn.cursor()
        cursor.execute(
            f"""
            SELECT timestamp, ai_state
            FROM session_logs
            WHERE user = ? AND timestamp >= {query_modifier}
            ORDER BY timestamp ASC
            """,
            (user_name,),
        )
        logs = cursor.fetchall()

    if len(logs) < 1:
        messagebox.showinfo("Not Enough Data", f"No data found for the {time_range} timeframe.", parent=root)
        return

    state_durations = {
        "Good Posture": 0.0,
        "Slouching": 0.0,
        "Phone Distraction": 0.0,
        "Drowsy / Sleeping": 0.0,
        "Not At Desk": 0.0,
    }

    for i in range(len(logs) - 1):
        t1 = datetime.strptime(logs[i][0], "%Y-%m-%d %H:%M:%S")
        t2 = datetime.strptime(logs[i + 1][0], "%Y-%m-%d %H:%M:%S")
        duration = (t2 - t1).total_seconds()
        if 0 <= duration < 3600:
            logged_state = logs[i][1]
            if logged_state in state_durations:
                state_durations[logged_state] += duration

    last_log_time = datetime.strptime(logs[-1][0], "%Y-%m-%d %H:%M:%S")
    time_to_now = (datetime.now() - last_log_time).total_seconds()
    if 0 <= time_to_now < 3600:
        last_logged_state = logs[-1][1]
        if last_logged_state in state_durations:
            state_durations[last_logged_state] += time_to_now

    total_tracked_time = sum(state_durations.values())
    if total_tracked_time < 5:
        messagebox.showinfo("Report Error", "Gathering data... please work for a few more seconds.", parent=root)
        return

    labels, sizes, colors, bar_labels, bar_sizes = [], [], [], [], []
    color_map = {
        "Good Posture": "#34D399",
        "Slouching": "#FBBF24",
        "Phone Distraction": "#F87171",
        "Drowsy / Sleeping": "#818CF8",
        "Not At Desk": "#8B98A8",
    }

    for st, dur in sorted(state_durations.items(), key=lambda item: item[1], reverse=True):
        if dur > 0:
            labels.append(f"{st} ({format_time(dur)})")
            sizes.append(dur)
            colors.append(color_map[st])
            bar_labels.append(st)
            bar_sizes.append(dur / 60.0)

    efficiency_score = int((state_durations["Good Posture"] / total_tracked_time) * 100)

    plt.style.use("dark_background")
    fig = plt.figure(figsize=(11, 5.5))
    fig.patch.set_facecolor("#0F1318")
    fig.canvas.manager.set_window_title("DeskBot OS - Executive Analytics")

    gs = GridSpec(1, 2, width_ratios=[1.2, 1])
    ax1 = fig.add_subplot(gs[0])
    ax2 = fig.add_subplot(gs[1])
    ax1.set_facecolor("#171C23")
    ax2.set_facecolor("#171C23")

    wedges, _, autotexts = ax1.pie(
        sizes,
        colors=colors,
        autopct="%1.1f%%",
        startangle=140,
        pctdistance=0.82,
        explode=[0.02] * len(sizes),
        wedgeprops=dict(width=0.4, edgecolor="#0F1318", linewidth=2),
    )
    plt.setp(autotexts, size=10, weight="bold", color="white")
    ax1.legend(
        wedges,
        labels,
        title="State Breakdown",
        loc="center left",
        bbox_to_anchor=(0.9, 0, 0.5, 1),
        frameon=False,
        fontsize=10,
        title_fontsize=12,
    )
    ax1.text(0, 0, f"INDEX\n{efficiency_score}%", ha="center", va="center", fontsize=19, fontweight="bold", color="#38BDF8")
    ax1.set_title(f"{title_text} Overview", fontsize=13, fontweight="bold", color="white", fontfamily="monospace")

    y_pos = np.arange(len(bar_labels))
    bars = ax2.barh(y_pos, bar_sizes, color=colors, edgecolor="#2B3440", height=0.55)
    ax2.set_yticks(y_pos)
    ax2.set_yticklabels(bar_labels, fontsize=10, fontfamily="monospace")
    ax2.invert_yaxis()
    ax2.set_xlabel("Total Minutes", fontsize=10, color="#8B98A8", fontfamily="monospace")
    ax2.set_title("Absolute Time Distribution", fontsize=13, fontweight="bold", color="white", fontfamily="monospace")

    max_bar = max(bar_sizes) if bar_sizes else 1.0
    for bar in bars:
        width = bar.get_width()
        ax2.text(
            width + (max_bar * 0.02),
            bar.get_y() + bar.get_height() / 2,
            f"{int(width)}m",
            ha="left",
            va="center",
            fontsize=9,
            color="white",
            fontfamily="monospace",
        )

    ax2.spines["top"].set_visible(False)
    ax2.spines["right"].set_visible(False)
    ax2.spines["left"].set_color("#2B3440")
    ax2.spines["bottom"].set_color("#2B3440")
    ax2.xaxis.grid(True, linestyle="--", alpha=0.2, color="#8B98A8")

    current_time_str = datetime.now().strftime("%B %d, %Y | %I:%M %p")
    fig.suptitle(
        f"DeskBot Advanced Analytics // {user_name.upper()}",
        fontsize=15,
        fontweight="bold",
        y=0.98,
        color="#38BDF8",
        fontfamily="monospace",
    )
    fig.text(
        0.5,
        0.02,
        f"Total Tracked Time: {format_time(total_tracked_time)}  |  Report Generated Locally: {current_time_str}",
        ha="center",
        fontsize=9,
        color="#8B98A8",
        fontfamily="monospace",
    )

    plt.tight_layout(rect=[0, 0.05, 1, 0.9])
    plt.show(block=False)
    plt.pause(0.05)


# ==========================================
# --- 4. HYBRID NETWORK ENGINE ---
# ==========================================
AWS_ENDPOINT = app_config["aws"]["endpoint"]
AWS_PORT = int(app_config["aws"]["port"])
AWS_CLIENT_ID = app_config["device_id"] + "_Laptop"
AWS_LIVE_TOPIC = "deskbot/posture/live"
AWS_SYNC_TOPIC = "deskbot/analytics/sync"

UDP_IP = app_config["network"].get("udp_broadcast_ip", "255.255.255.255")
UDP_PORT = int(app_config["network"].get("udp_port", 4210))
HEARTBEAT_SEC = float(app_config["network"].get("cloud_heartbeat_sec", 30.0))
SCORE_DELTA_THRESHOLD = int(app_config["network"].get("score_delta_threshold", 5))
MAX_AWS_PAYLOAD_BYTES = 120_000

udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
udp_sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
udp_sock.setblocking(False)

udp_send_failures = 0
last_udp_err_time = 0.0


def broadcast_lan_udp(payload_dict):
    """Non-blocking LAN UDP broadcast preserving existing keys and port."""
    global udp_send_failures, last_udp_err_time
    try:
        raw_bytes = json.dumps(payload_dict, separators=(",", ":")).encode("utf-8")
        udp_sock.sendto(raw_bytes, (UDP_IP, UDP_PORT))
    except OSError as exc:
        udp_send_failures += 1
        now_m = time.monotonic()
        if now_m - last_udp_err_time > 15.0:
            print(f"[UDP INFO] Broadcast skipped ({exc.strerror or exc}).")
            last_udp_err_time = now_m


aws_connected = False
mqtt_configured = False
initial_connect_done = False
publish_attempts = 0
publish_accepted = 0
publish_acked = 0
publish_failed = 0
live_updates_coalesced = 0
historical_batches_pending = 0

live_tx_queue = queue.Queue(maxsize=8)
batch_tx_queue = queue.Queue()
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
    aws_connected = False


def on_aws_online():
    global aws_connected
    if not aws_connected:
        print("[AWS] Connection restored. Cloud telemetry active.")
    aws_connected = True


def _on_puback(mid, *args):
    """Called when QoS 1 historical batch receives PUBACK from broker."""
    global publish_acked
    try:
        mid_int = int(mid)
    except (TypeError, ValueError):
        return

    row_ids = None
    with pending_batch_lock:
        row_ids = pending_batch_ack.pop(mid_int, None)
        if row_ids is None:
            early_acked_mids.add(mid_int)
        else:
            publish_acked += 1
        _refresh_pending_count_locked()

    if row_ids:
        acked_row_ids_queue.put(row_ids)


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


def _try_connect_aws():
    global aws_connected, mqtt_configured, initial_connect_done
    if "YOUR_NEW" in str(AWS_ENDPOINT) or not AWS_ENDPOINT:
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
        print("[AWS] Connected to IoT Core.")
    return aws_connected


def aws_worker_loop():
    """Background MQTT worker: handles initial connect/missing certs, lets SDK auto-reconnect after initial connect."""
    global aws_connected, publish_attempts, publish_accepted, publish_acked, publish_failed
    last_aws_error_time = 0.0
    last_cert_warn_time = 0.0

    while state["running"]:
        if not aws_connected and not initial_connect_done:
            try:
                if not _try_connect_aws():
                    now_m = time.monotonic()
                    if now_m - last_cert_warn_time > 20.0:
                        print(f"[AWS OFFLINE] Waiting for valid endpoint/certs in {CERTS_DIR}.")
                        last_cert_warn_time = now_m
                    for _ in range(30):
                        if not state["running"]:
                            return
                        time.sleep(0.1)
                    continue
            except Exception as exc:
                now_m = time.monotonic()
                if now_m - last_aws_error_time > 15.0:
                    print(f"[AWS OFFLINE] Connection retry ({type(exc).__name__}).")
                    last_aws_error_time = now_m
                for _ in range(30):
                    if not state["running"]:
                        return
                    time.sleep(0.1)
                continue

        if not aws_connected and initial_connect_done:
            for _ in range(5):
                if not state["running"]:
                    return
                time.sleep(0.1)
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
                    last_aws_error_time = now_m
                continue
        except queue.Empty:
            pass

        try:
            topic, payload_str = live_tx_queue.get(timeout=0.25)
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
        except Exception as exc:
            publish_failed += 1
            aws_connected = False
            now_m = time.monotonic()
            if now_m - last_aws_error_time > 5.0:
                print(f"[AWS Warning] Live publish interrupted ({type(exc).__name__}). Entering Offline Mode.")
                last_aws_error_time = now_m


def enqueue_live_publish(topic, payload_dict):
    """Non-blocking live QoS 0 enqueue; coalesces stale live items if full."""
    global live_updates_coalesced
    if not aws_connected:
        return False
    payload_str = json.dumps(payload_dict, separators=(",", ":"))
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
        return False
    batch_tx_queue.put((topic, payload_str, list(row_ids)))
    with pending_batch_lock:
        _refresh_pending_count_locked()
    return True


# ==========================================
# --- 5. UI MOUSE & MODAL CALLBACKS ---
# ==========================================
last_click_time = 0.0
ui_state = {
    "hover": None,
    "exit_armed_mono": -9.0,
    "debug": False,
    "toast_text": "",
    "toast_until_mono": 0.0,
    "toast_color": (56, 189, 248),
}


def _set_toast(text, color=(56, 189, 248), duration_sec=2.0):
    ui_state["toast_text"] = text
    ui_state["toast_color"] = color
    ui_state["toast_until_mono"] = time.monotonic() + duration_sec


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

    elif action == "SETTING":
        def _ask_delays():
            sl = simpledialog.askinteger("Settings", "Slouch Delay (seconds, min 1):", initialvalue=state["slouch_delay"], minvalue=1, parent=root)
            dr = simpledialog.askinteger("Settings", "Drowsy Delay (seconds, min 1):", initialvalue=state["drowsy_delay"], minvalue=1, parent=root)
            ph = simpledialog.askinteger("Settings", "Phone Delay (seconds, min 1):", initialvalue=state["phone_delay"], minvalue=1, parent=root)
            return sl, dr, ph

        sl, dr, ph = _run_modal_with_pause(_ask_delays)
        if sl is not None:
            state["slouch_delay"] = max(1, sl)
            app_config["ai_delays"]["slouch_delay"] = state["slouch_delay"]
        if dr is not None:
            state["drowsy_delay"] = max(1, dr)
            app_config["ai_delays"]["drowsy_delay"] = state["drowsy_delay"]
        if ph is not None:
            state["phone_delay"] = max(1, ph)
            app_config["ai_delays"]["phone_delay"] = state["phone_delay"]
        with open(CONFIG_FILE, "w", encoding="utf-8") as f:
            json.dump(app_config, f, indent=4)
        _set_toast("DELAYS UPDATED", (52, 211, 153), 1.6)

    elif action == "SYNC":
        if not aws_connected:
            _set_toast("OFFLINE — SAVED LOCALLY", (251, 191, 36), 2.2)
            return

        if in_flight_batch_count > 0 or batch_tx_queue.qsize() > 0:
            _set_toast("SYNC IN PROGRESS", (56, 189, 248), 2.0)
            return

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

    elif action == "REPORT":
        def _ask_report():
            choice = simpledialog.askinteger(
                "Analytics Engine",
                "Select Report Type:\n\n1 = Daily (Today)\n2 = Weekly (Last 7 Days)\n3 = Monthly (Last 30 Days)",
                parent=root,
                minvalue=1,
                maxvalue=3,
            )
            if choice == 1:
                generate_report(state["current_user"], "Daily")
            elif choice == 2:
                generate_report(state["current_user"], "Weekly")
            elif choice == 3:
                generate_report(state["current_user"], "Monthly")

        _run_modal_with_pause(_ask_report)

    elif action == "EXIT":
        if (current_m - ui_state["exit_armed_mono"]) < 3.0:
            state["running"] = False
        else:
            ui_state["exit_armed_mono"] = current_m
            _set_toast("CLICK EXIT AGAIN TO QUIT", (248, 113, 113), 2.5)


# ==========================================
# --- 6. GEOMETRY & MODEL UTILITIES ---
# ==========================================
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


def fit_aspect_preserving(frame, target_w=CAM_W, target_h=CAM_H, bg_bgr=(15, 19, 24)):
    """Fits camera frame into target_w x target_h without stretching; returns (img, x_off, y_off, fit_w, fit_h)."""
    src_h, src_w = frame.shape[:2]
    if src_w == target_w and src_h == target_h:
        return frame, 0, 0, target_w, target_h
    scale = min(target_w / max(1, src_w), target_h / max(1, src_h))
    fit_w = max(1, int(round(src_w * scale)))
    fit_h = max(1, int(round(src_h * scale)))
    interp = cv2.INTER_AREA if scale < 1.0 else cv2.INTER_LINEAR
    resized = cv2.resize(frame, (fit_w, fit_h), interpolation=interp)
    out = np.empty((target_h, target_w, 3), dtype=np.uint8)
    out[:] = bg_bgr
    x_off = (target_w - fit_w) // 2
    y_off = (target_h - fit_h) // 2
    out[y_off : y_off + fit_h, x_off : x_off + fit_w] = resized
    return out, x_off, y_off, fit_w, fit_h


def calculate_geometric_features(lm_list):
    nose = np.array([lm_list[0].x, lm_list[0].y])
    shoulder_l = np.array([lm_list[11].x, lm_list[11].y])
    shoulder_r = np.array([lm_list[12].x, lm_list[12].y])
    shoulder_width = np.linalg.norm(shoulder_l - shoulder_r)
    shoulder_midpoint = (shoulder_l + shoulder_r) / 2.0
    neck_length = np.linalg.norm(nose - shoulder_midpoint)
    slouch_ratio = neck_length / (shoulder_width + 1e-6)
    delta_y = shoulder_r[1] - shoulder_l[1]
    delta_x = shoulder_r[0] - shoulder_l[0]
    shoulder_tilt_angle = np.degrees(np.arctan2(delta_y, delta_x))
    return [
        shoulder_width,
        neck_length,
        slouch_ratio,
        shoulder_tilt_angle,
        lm_list[0].x,
        lm_list[0].y,
        lm_list[1].x,
        lm_list[1].y,
        lm_list[2].x,
        lm_list[2].y,
        lm_list[11].x,
        lm_list[11].y,
        lm_list[12].x,
        lm_list[12].y,
    ]


def calculate_ear(face_landmarks_list, w, h):
    left_eye = [33, 160, 158, 133, 153, 144]
    right_eye = [362, 385, 387, 263, 373, 380]

    def get_pt(idx):
        return np.array([face_landmarks_list[idx].x * w, face_landmarks_list[idx].y * h])

    def eye_ratio(eye_pts):
        p = [get_pt(i) for i in eye_pts]
        vert = np.linalg.norm(p[1] - p[5]) + np.linalg.norm(p[2] - p[4])
        horz = np.linalg.norm(p[0] - p[3])
        return vert / (2.0 * horz + 1e-6)

    return (eye_ratio(left_eye) + eye_ratio(right_eye)) / 2.0


# ==========================================
# --- 7. COMPACT v3.8 HUD RENDERER ---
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


class DeskBotHudRendererV38:
    """Compact 860x540 companion HUD designed to sit cleanly alongside daily desktop tasks."""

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

    def _draw_meter(self, canvas, y, label, current, maximum):
        x1, x2 = SX1 + 10, SX2 - 10
        denom = max(1.0, float(maximum))
        ratio = min(max(float(current) / denom, 0.0), 1.0)
        meter_col = TOKENS["ok"] if ratio < 0.50 else (TOKENS["warn"] if ratio < 0.85 else TOKENS["bad"])
        _put_label(canvas, label, x1, y, scale=0.38, color=TOKENS["mute"], thick=1)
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

        cv2.rectangle(canvas, (0, 0), (CAM_W - 1, 3), st_col, -1)
        _draw_pill_chip(canvas, 14, 14, st.upper(), st_col, scale=0.46)

        if smoothed_landmarks := ctx.get("smoothed_landmarks"):
            self._draw_skeleton(canvas, smoothed_landmarks, st_col if st != "Good Posture" else TOKENS["acc"])
        if smoothed_bbox := ctx.get("smoothed_bbox"):
            self._draw_phone_bbox(canvas, smoothed_bbox, ctx.get("bbox_conf"))

        now_m = time.monotonic()
        if ui_state["toast_text"] and now_m < ui_state["toast_until_mono"]:
            toast_w = cv2.getTextSize(ui_state["toast_text"], HUD_FONT, 0.44, 1)[0][0] + 38
            _draw_pill_chip(canvas, (CAM_W - toast_w) // 2, CAM_H - 42, ui_state["toast_text"], ui_state["toast_color"], scale=0.44)

        if ui_state["debug"]:
            _put_label(
                canvas,
                f"DBG P/A/Q: {ctx['pub_accepted']}/{ctx['pub_acked']}/{ctx['batches_pending']} | COAL: {ctx['coalesced']}",
                14,
                CAM_H - 12,
                scale=0.38,
                color=TOKENS["text"],
                thick=1,
            )

        # Right sidebar (x=640..860)
        canvas[:, CAM_W:CANVAS_W] = self.sidebar_base
        cv2.circle(canvas, (SX2 - 4, 21), 4, TOKENS["ok"] if aws else TOKENS["warn"], -1, HUD_AA)
        _put_label(canvas, "AWS" if aws else "LAN", SX2 - 13, 25, scale=0.36, color=TOKENS["mute"], thick=1, right=True)

        focus_val = int(ctx["focus"])
        focus_col = TOKENS["ok"] if focus_val >= 70 else (TOKENS["warn"] if focus_val >= 40 else TOKENS["bad"])
        self._draw_card(canvas, 44, 128, "FOCUS")
        _put_label(canvas, str(focus_val), SX1 + 12, 92, scale=1.55, color=focus_col, thick=2)
        _put_label(canvas, "/100", SX2 - 10, 92, scale=0.40, color=TOKENS["mute"], thick=1, right=True)
        _put_label(canvas, st, SX1 + 12, 116, scale=0.44, color=st_col, thick=1)

        self._draw_card(canvas, 136, 232, "PENALTY TIMERS")
        self._draw_meter(canvas, 168, "SLOUCH", ctx["slouch_acc"], ctx["slouch_delay"])
        self._draw_meter(canvas, 192, "DROWSY", ctx["drowsy_acc"], ctx["drowsy_delay"])
        self._draw_meter(canvas, 216, "PHONE", ctx["phone_acc"], ctx["phone_delay"])

        self._draw_card(canvas, 240, 344, "SYSTEM")
        uptime_min = int((now_m - self.start_monotonic) // 60)
        fps_capped = min(MAX_DISPLAY_FPS, float(ctx["fps"]))
        sys_rows = (
            ("OP", ctx["operator"][:12], TOKENS["text"]),
            ("SPINE", f"{ctx['slouch_ratio']:.2f}", TOKENS["ok"] if ctx["slouch_ratio"] > 0.70 else TOKENS["bad"]),
            ("UPLINK", "AWS+LAN" if aws else "LAN ONLY", TOKENS["ok"] if aws else TOKENS["warn"]),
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
        self._draw_button(canvas, "REPORT", "STATS", "normal", scale=0.39)
        self._draw_button(canvas, "SETTING", "DELAYS", "normal", scale=0.39)

        armed = (now_m - ui_state["exit_armed_mono"]) < 3.0
        self._draw_button(canvas, "EXIT", "AGAIN?" if armed else "EXIT", "alert" if armed else "normal", scale=0.39)

        _put_label(canvas, "[P] Pause  [D] Debug", SX1 + 4, 518, scale=0.36, color=TOKENS["mute"], thick=1)


# ==========================================
# --- 8. MAIN ENGINE LOOP ---
# ==========================================
def main():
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

    try:
        model_data = joblib.load(rf_pkl_path)
        rf_model, scaler = validate_rf_bundle(model_data)
    except Exception as exc:
        messagebox.showerror("Model Load Error", f"Failed to validate posture model:\n{exc}", parent=root)
        return

    BaseOptions = mp.tasks.BaseOptions
    VisionRunningMode = mp.tasks.vision.RunningMode

    landmarker = None
    object_detector = None
    face_landmarker = None
    cap = None
    aws_thread = None
    hud = DeskBotHudRendererV38()
    canvas = np.empty((CAM_H, CANVAS_W, 3), dtype=np.uint8)

    try:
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
                max_results=2,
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

        cv2.namedWindow(WINDOW_TITLE)
        cv2.setMouseCallback(WINDOW_TITLE, mouse_click)

        cap = cv2.VideoCapture(0)
        if not cap.isOpened():
            messagebox.showerror("Camera Error", "Unable to open camera (index 0).", parent=root)
            return

        cap.set(cv2.CAP_PROP_FRAME_WIDTH, CAM_W)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, CAM_H)
        actual_w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        actual_h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        print(f"[CAMERA] Capture initialized at {actual_w}x{actual_h} (panel {CAM_W}x{CAM_H}).")

        aws_thread = threading.Thread(target=aws_worker_loop, daemon=True)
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
        last_logged_state = ""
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

        print("[HUD] Starting DeskBot HUD v3.8...")

        while state["running"]:
            flush_acked_rows_on_main_thread()

            ret, raw_frame = cap.read()
            if not ret or raw_frame is None:
                print("[CAMERA WARNING] Frame read failed.")
                break

            raw_frame = cv2.flip(raw_frame, 1)
            cam_panel, x_off, y_off, fit_w, fit_h = fit_aspect_preserving(raw_frame, CAM_W, CAM_H, TOKENS["bg"])

            now_mono = time.monotonic()
            delta_time = min(0.5, max(1e-3, now_mono - last_mono))
            last_mono = now_mono
            inst_fps = min(MAX_DISPLAY_FPS, 1.0 / delta_time)
            fps_smooth = fps_smooth * 0.85 + inst_fps * 0.15 if fps_smooth > 0 else inst_fps

            mp_ts_ms = max(last_mp_ts_ms + 1, int(now_mono * 1000))
            last_mp_ts_ms = mp_ts_ms
            frame_counter += 1

            if not state["paused"]:
                if frame_counter % 3 == 0:
                    pose_dt = min(0.5, max(1e-4, now_mono - last_pose_mono))
                    obj_dt = min(0.5, max(1e-4, now_mono - last_obj_mono))
                    face_dt = min(0.5, max(1e-4, now_mono - last_face_mono))

                    rgb_frame = cv2.cvtColor(raw_frame, cv2.COLOR_BGR2RGB)
                    mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)
                    src_h, src_w = raw_frame.shape[:2]

                    obj_result = object_detector.detect_for_video(mp_image, mp_ts_ms)
                    last_obj_mono = now_mono
                    if obj_result.detections:
                        det0 = obj_result.detections[0]
                        bbox = det0.bounding_box
                        sx = x_off + (bbox.origin_x / max(1, src_w)) * fit_w
                        sy = y_off + (bbox.origin_y / max(1, src_h)) * fit_h
                        sw = (bbox.width / max(1, src_w)) * fit_w
                        sh = (bbox.height / max(1, src_h)) * fit_h
                        target_bbox = [sx, sy, sw, sh]
                        bbox_conf = det0.categories[0].score if det0.categories else None
                        phone_accumulated += obj_dt
                    else:
                        target_bbox = None
                        bbox_conf = None
                        phone_accumulated = max(0.0, phone_accumulated - obj_dt)

                    face_result = face_landmarker.detect_for_video(mp_image, mp_ts_ms)
                    last_face_mono = now_mono
                    is_drowsy_frame = False
                    if face_result.face_landmarks:
                        if calculate_ear(face_result.face_landmarks[0], src_w, src_h) < 0.22:
                            drowsy_accumulated += face_dt
                            is_drowsy_frame = True
                    if not is_drowsy_frame:
                        drowsy_accumulated = max(0.0, drowsy_accumulated - face_dt * 2.0)

                    pose_result = landmarker.detect_for_video(mp_image, mp_ts_ms)
                    last_pose_mono = now_mono
                    if pose_result.pose_landmarks:
                        lm = pose_result.pose_landmarks[0]
                        target_landmarks = lm
                        features = calculate_geometric_features(lm)
                        current_slouch_ratio = features[2]

                        features_scaled = scaler.transform([features])
                        probs = rf_model.predict_proba(features_scaled)[0]
                        max_index = int(np.argmax(probs))
                        raw_prediction = rf_model.classes_[max_index]

                        if raw_prediction == "Slouching" and current_slouch_ratio > 0.70:
                            raw_prediction = "Good Posture"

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

                final_state = "Good Posture"
                if len(prediction_history) > 0:
                    if prediction_history.count("Not At Desk") > 5:
                        final_state = "Not At Desk"
                    elif phone_accumulated >= state["phone_delay"]:
                        final_state = "Phone Distraction"
                    elif drowsy_accumulated >= state["drowsy_delay"]:
                        final_state = "Drowsy / Sleeping"
                    elif slouch_accumulated >= state["slouch_delay"]:
                        final_state = "Slouching"

                if final_state != last_logged_state and final_state != "Not At Desk":
                    record_session_log(state["current_user"], final_state)
                    last_logged_state = final_state

                penalty = int((slouch_accumulated * 2) + (phone_accumulated * 3) + (drowsy_accumulated * 5))
                live_focus_score = max(0, 100 - penalty)

                state_changed = final_state != last_published_state
                score_shifted = abs(live_focus_score - last_published_score) >= SCORE_DELTA_THRESHOLD
                heartbeat_due = (now_mono - last_cloud_publish_mono) >= HEARTBEAT_SEC

                telemetry_payload = {"posture": final_state, "focusScore": live_focus_score}

                if state_changed or (now_mono - last_udp_broadcast_mono >= 2.0):
                    broadcast_lan_udp(telemetry_payload)
                    last_udp_broadcast_mono = now_mono

                if state_changed or score_shifted or heartbeat_due:
                    if enqueue_live_publish(AWS_LIVE_TOPIC, telemetry_payload):
                        last_published_state = final_state
                        last_published_score = live_focus_score
                        last_cloud_publish_mono = now_mono
            else:
                final_state = "Paused"
                last_pose_mono = now_mono
                last_obj_mono = now_mono
                last_face_mono = now_mono

            if target_landmarks and not state["paused"]:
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

            if target_bbox and not state["paused"]:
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

            canvas[:, :CAM_W] = cam_panel
            hud.render(
                canvas,
                {
                    "operator": state["current_user"],
                    "final_state": final_state,
                    "focus": live_focus_score,
                    "paused": state["paused"],
                    "slouch_delay": state["slouch_delay"],
                    "drowsy_delay": state["drowsy_delay"],
                    "phone_delay": state["phone_delay"],
                    "slouch_acc": slouch_accumulated,
                    "drowsy_acc": drowsy_accumulated,
                    "phone_acc": phone_accumulated,
                    "slouch_ratio": current_slouch_ratio,
                    "aws_connected": aws_connected,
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
            elif key == ord("d"):
                ui_state["debug"] = not ui_state["debug"]

            try:
                if cv2.getWindowProperty(WINDOW_TITLE, cv2.WND_PROP_VISIBLE) < 1:
                    state["running"] = False
                    break
            except Exception:
                state["running"] = False
                break

    finally:
        state["running"] = False
        if aws_thread is not None and aws_thread.is_alive():
            aws_thread.join(timeout=4.0)
        try:
            if mqtt_configured:
                mqtt_client.disconnect()
        except Exception:
            pass
        if cap is not None:
            try:
                cap.release()
            except Exception:
                pass
        for task_obj in (landmarker, object_detector, face_landmarker):
            if task_obj is not None:
                try:
                    task_obj.close()
                except Exception:
                    pass
        try:
            udp_sock.close()
        except Exception:
            pass
        try:
            cv2.destroyAllWindows()
        except Exception:
            pass
        try:
            with db_lock:
                db_conn.close()
        except Exception:
            pass


if __name__ == "__main__":
    main()