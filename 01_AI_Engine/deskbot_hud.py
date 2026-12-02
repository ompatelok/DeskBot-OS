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
WINDOW_TITLE = "DeskBot Cyber-HUD v3.5"

DEFAULT_CONFIG = {
    "version": "3.5.0-CleanHUD",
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
# --- 1. SETTINGS, STATE & PROFILES ---
# ==========================================
state = {
    "current_user": "Om Kasvala",
    "profiles": ["Om Kasvala", "Guest"],
    "slouch_delay": app_config["ai_delays"]["slouch_delay"],
    "drowsy_delay": app_config["ai_delays"]["drowsy_delay"],
    "phone_delay": app_config["ai_delays"]["phone_delay"],
    "running": True,
}

# Preserved button coordinates
BTN_USER = (600, 30, 780, 70)
BTN_SETTING = (600, 90, 780, 130)
BTN_SYNC = (600, 150, 780, 190)
BTN_REPORT = (600, 210, 780, 250)
BTN_EXIT = (600, 530, 780, 570)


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
sync_in_flight = False


def record_session_log(user_name, ai_state):
    with db_lock:
        cur = db_conn.cursor()
        cur.execute(
            "INSERT INTO session_logs (user, ai_state, synced_to_cloud) VALUES (?, ?, 0)",
            (user_name, ai_state),
        )
        db_conn.commit()


def flush_acked_rows_on_main_thread():
    """Marks rows synced only after actual MQTT publish/ACK confirmation arrives from worker."""
    global sync_in_flight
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
        sync_in_flight = False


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
        "Not At Desk": "#7D8B9C",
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
    fig = plt.figure(figsize=(12, 6))
    fig.patch.set_facecolor("#0B0F14")
    fig.canvas.manager.set_window_title("DeskBot OS - Executive Analytics")

    gs = GridSpec(1, 2, width_ratios=[1.2, 1])
    ax1 = fig.add_subplot(gs[0])
    ax2 = fig.add_subplot(gs[1])
    ax1.set_facecolor("#121820")
    ax2.set_facecolor("#121820")

    wedges, _, autotexts = ax1.pie(
        sizes,
        colors=colors,
        autopct="%1.1f%%",
        startangle=140,
        pctdistance=0.82,
        explode=[0.02] * len(sizes),
        wedgeprops=dict(width=0.4, edgecolor="#0B0F14", linewidth=2),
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
    bars = ax2.barh(y_pos, bar_sizes, color=colors, edgecolor="#263140", height=0.55)
    ax2.set_yticks(y_pos)
    ax2.set_yticklabels(bar_labels, fontsize=10, fontfamily="monospace")
    ax2.invert_yaxis()
    ax2.set_xlabel("Total Minutes", fontsize=10, color="#7D8B9C", fontfamily="monospace")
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
    ax2.spines["left"].set_color("#263140")
    ax2.spines["bottom"].set_color("#263140")
    ax2.xaxis.grid(True, linestyle="--", alpha=0.2, color="#7D8B9C")

    current_time_str = datetime.now().strftime("%B %d, %Y | %I:%M %p")
    fig.suptitle(
        f"DeskBot Advanced Analytics // {user_name.upper()}",
        fontsize=16,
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
        color="#7D8B9C",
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


def _on_puback(mid):
    """Called when QoS 1 historical batch receives PUBACK from broker."""
    global publish_acked, historical_batches_pending
    row_ids = None
    with pending_batch_lock:
        row_ids = pending_batch_ack.pop(mid, None)
    publish_acked += 1
    historical_batches_pending = max(0, batch_tx_queue.qsize() + len(pending_batch_ack))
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
    if common_prefixes:
        prefix = common_prefixes[-1]
        return root_ca, cert_map[prefix], key_map[prefix]
    return root_ca, cert_files[0], key_files[0]


def _try_connect_aws():
    global aws_connected, mqtt_configured
    if "YOUR_NEW" in str(AWS_ENDPOINT) or not AWS_ENDPOINT:
        return False
    root_ca, cert_path, key_path = _resolve_cert_pair(CERTS_DIR)
    if not root_ca or not cert_path or not key_path:
        return False
    if not mqtt_configured:
        mqtt_client.configureCredentials(root_ca, key_path, cert_path)
        mqtt_configured = True
    mqtt_client.connect()
    aws_connected = True
    print("[AWS] Connected to IoT Core.")
    return True


def aws_worker_loop():
    """Background MQTT worker: retries missing certs/network without exiting, preserves batches."""
    global aws_connected, publish_attempts, publish_accepted, publish_failed, historical_batches_pending
    last_aws_error_time = 0.0
    last_cert_warn_time = 0.0

    while state["running"]:
        if not aws_connected:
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

        try:
            item = batch_tx_queue.get_nowait()
            topic, payload_str, row_ids = item
            publish_attempts += 1
            try:
                pub_handle = mqtt_client.publishAsync(topic, payload_str, 1, ackCallback=_on_puback)
                mid = getattr(pub_handle, "mid", None) if pub_handle is not None else None
                publish_accepted += 1
                if mid is not None:
                    with pending_batch_lock:
                        pending_batch_ack[mid] = row_ids
                else:
                    acked_row_ids_queue.put(row_ids)
                    publish_acked += 1
                historical_batches_pending = max(0, batch_tx_queue.qsize() + len(pending_batch_ack))
            except Exception as exc:
                publish_failed += 1
                aws_connected = False
                batch_tx_queue.put(item)
                historical_batches_pending = batch_tx_queue.qsize() + len(pending_batch_ack)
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


aws_thread = threading.Thread(target=aws_worker_loop, daemon=True)
aws_thread.start()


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
    global historical_batches_pending
    if not aws_connected:
        return False
    payload_str = json.dumps(payload_dict, separators=(",", ":"))
    if len(payload_str.encode("utf-8")) > MAX_AWS_PAYLOAD_BYTES:
        print("[AWS Warning] Batch payload exceeded safe size limit.")
        return False
    batch_tx_queue.put((topic, payload_str, list(row_ids)))
    with pending_batch_lock:
        historical_batches_pending = batch_tx_queue.qsize() + len(pending_batch_ack)
    return True


# ==========================================
# --- 5. UI MOUSE CALLBACK ---
# ==========================================
last_click_time = 0.0


def mouse_click(event, x, y, flags, param):
    global state, last_click_time, sync_in_flight

    if event == cv2.EVENT_LBUTTONDOWN:
        current_m = time.monotonic()
        if current_m - last_click_time < 0.5:
            return
        last_click_time = current_m

        if BTN_USER[0] < x < BTN_USER[2] and BTN_USER[1] < y < BTN_USER[3]:
            new_user = simpledialog.askstring("Add User", "Enter new user name:", parent=root)
            if new_user and new_user.strip():
                clean_name = new_user.strip()
                if clean_name not in state["profiles"]:
                    state["profiles"].append(clean_name)
                state["current_user"] = clean_name

        elif BTN_SETTING[0] < x < BTN_SETTING[2] and BTN_SETTING[1] < y < BTN_SETTING[3]:
            sl = simpledialog.askinteger("Settings", "Slouch Delay (seconds, min 1):", initialvalue=state["slouch_delay"], minvalue=1, parent=root)
            dr = simpledialog.askinteger("Settings", "Drowsy Delay (seconds, min 1):", initialvalue=state["drowsy_delay"], minvalue=1, parent=root)
            ph = simpledialog.askinteger("Settings", "Phone Delay (seconds, min 1):", initialvalue=state["phone_delay"], minvalue=1, parent=root)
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

        elif BTN_SYNC[0] < x < BTN_SYNC[2] and BTN_SYNC[1] < y < BTN_SYNC[3]:
            if not aws_connected:
                messagebox.showwarning("AWS Offline", "AWS IoT Core is currently offline. Records safely stored locally.", parent=root)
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
                    sync_in_flight = True
                    messagebox.showinfo(
                        "AWS Batch Sync",
                        f"Queued {total_queued_rows} records in {batches_queued} QoS-1 batch(es). Rows mark synced upon broker ACK.",
                        parent=root,
                    )
            else:
                messagebox.showinfo("AWS Sync", "All local data is already synced.", parent=root)

        elif BTN_REPORT[0] < x < BTN_REPORT[2] and BTN_REPORT[1] < y < BTN_REPORT[3]:
            report_choice = simpledialog.askinteger(
                "Analytics Engine",
                "Select Report Type:\n\n1 = Daily (Today)\n2 = Weekly (Last 7 Days)\n3 = Monthly (Last 30 Days)",
                parent=root,
                minvalue=1,
                maxvalue=3,
            )
            if report_choice == 1:
                generate_report(state["current_user"], "Daily")
            elif report_choice == 2:
                generate_report(state["current_user"], "Weekly")
            elif report_choice == 3:
                generate_report(state["current_user"], "Monthly")

        elif BTN_EXIT[0] < x < BTN_EXIT[2] and BTN_EXIT[1] < y < BTN_EXIT[3]:
            state["running"] = False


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
# --- 7. OPEN-CANVAS HUD RENDERER (v3.5) ---
# ==========================================
HUD_FONT = cv2.FONT_HERSHEY_SIMPLEX
HUD_AA = cv2.LINE_AA
COL_CYAN = (255, 240, 0)
COL_GREEN = (53, 230, 163)
COL_AMBER = (36, 191, 251)
COL_CORAL = (113, 113, 248)
COL_LIGHT = (230, 237, 243)
COL_MUTED = (165, 175, 185)
COL_DARK = (14, 14, 16)
COL_SIDEBAR_BG = (16, 12, 10)
COL_SIDEBAR_LINE = (58, 42, 34)


class DeskBotOpenHudRenderer:
    """Clean, uncluttered HUD inspired by v3.0's open camera view with crisp telemetry & buttons."""

    def __init__(self):
        self.start_monotonic = time.monotonic()

    def _draw_text(self, img, text, pos, scale, color, thick=1, right=False):
        x, y = int(pos[0]), int(pos[1])
        if right:
            tw = cv2.getTextSize(text, HUD_FONT, scale, thick)[0][0]
            x -= tw
        cv2.putText(img, text, (x + 1, y + 1), HUD_FONT, scale, COL_DARK, thick, HUD_AA)
        cv2.putText(img, text, (x, y), HUD_FONT, scale, color, thick, HUD_AA)

    def _draw_bar(self, img, y, label, current, maximum, color):
        self._draw_text(img, label, (15, y), 0.40, COL_LIGHT, 1)
        denom = max(1.0, float(maximum))
        ratio = min(max(float(current) / denom, 0.0), 1.0)
        fill = int(ratio * 180)
        cv2.rectangle(img, (15, y + 7), (195, y + 13), (24, 18, 16), -1)
        cv2.rectangle(img, (15, y + 7), (195, y + 13), COL_SIDEBAR_LINE, 1)
        if fill > 0:
            cv2.rectangle(img, (15, y + 7), (15 + fill, y + 13), color, -1)

    def _draw_btn(self, img, rect, label, border_color=COL_CYAN, text_color=COL_CYAN, fill_color=(28, 20, 18)):
        x1, y1, x2, y2 = rect
        cv2.rectangle(img, (x1, y1), (x2, y2), fill_color, -1)
        cv2.rectangle(img, (x1, y1), (x2, y2), border_color, 1, HUD_AA)
        (tw, th), _ = cv2.getTextSize(label, HUD_FONT, 0.50, 1)
        tx = x1 + ((x2 - x1 - tw) // 2)
        ty = y1 + ((y2 - y1 + th) // 2)
        self._draw_text(img, label, (tx, ty), 0.50, text_color, 1)

    def _draw_skeleton(self, img, smoothed_landmarks):
        connections = [(11, 12), (11, 13), (13, 15), (12, 14), (14, 16), (0, 11), (0, 12)]
        for p1, p2 in connections:
            if p1 in smoothed_landmarks and p2 in smoothed_landmarks:
                x1, y1 = int(smoothed_landmarks[p1][0]), int(smoothed_landmarks[p1][1])
                x2, y2 = int(smoothed_landmarks[p2][0]), int(smoothed_landmarks[p2][1])
                cv2.line(img, (x1, y1), (x2, y2), COL_CYAN, 2, HUD_AA)
        for pt in smoothed_landmarks.values():
            cv2.circle(img, (int(pt[0]), int(pt[1])), 4, COL_GREEN, -1, HUD_AA)

    def _draw_bbox(self, img, bbox_xywh):
        sx, sy, sw, sh = [int(v) for v in bbox_xywh]
        cv2.rectangle(img, (sx, sy), (sx + sw, sy + sh), COL_CORAL, 2, HUD_AA)
        self._draw_text(img, "DISTRACTION DETECTED", (sx, max(16, sy - 8)), 0.45, COL_CORAL, 1)

    def render(self, frame, ctx):
        if smoothed_landmarks := ctx.get("smoothed_landmarks"):
            self._draw_skeleton(frame, smoothed_landmarks)
        if smoothed_bbox := ctx.get("smoothed_bbox"):
            self._draw_bbox(frame, smoothed_bbox)

        # Clean right sidebar (x=580..800) with zero text/button overlap
        cv2.rectangle(frame, (580, 0), (800, 600), COL_SIDEBAR_BG, -1)
        cv2.line(frame, (580, 0), (580, 600), COL_SIDEBAR_LINE, 1)

        sync_border = COL_CYAN if ctx["aws_connected"] else COL_MUTED
        sync_text = COL_GREEN if ctx["aws_connected"] else COL_MUTED
        self._draw_btn(frame, BTN_USER, "USER PROFILE", COL_CYAN, COL_CYAN)
        self._draw_btn(frame, BTN_SETTING, "AI DELAYS", COL_CYAN, COL_CYAN)
        self._draw_btn(frame, BTN_SYNC, "SYNC CLOUD", sync_border, sync_text)
        self._draw_btn(frame, BTN_REPORT, "ANALYTICS", COL_CYAN, COL_CYAN)

        uptime_min = int((time.monotonic() - self.start_monotonic) // 60)
        self._draw_text(frame, f"FPS {ctx['fps']:.0f} | UP {uptime_min}m", (600, 514), 0.42, COL_MUTED, 1)
        self._draw_btn(frame, BTN_EXIT, "TERMINATE", COL_CORAL, COL_CORAL, fill_color=(36, 18, 20))

        # Open top-left status & penalty bars (no heavy boxes blocking the camera view)
        self._draw_text(frame, f"OPERATOR // {ctx['operator'].upper()}", (15, 28), 0.50, COL_CYAN, 1)
        state_color = (
            COL_GREEN
            if ctx["final_state"] == "Good Posture"
            else (COL_AMBER if ctx["final_state"] == "Slouching" else COL_CORAL)
        )
        self._draw_text(frame, f"STATUS > {ctx['final_state'].upper()}", (15, 58), 0.64, state_color, 2)

        self._draw_bar(frame, 96, f"SLOUCH PENALTY // {ctx['slouch_delay']}s", ctx["slouch_acc"], ctx["slouch_delay"], COL_AMBER)
        self._draw_bar(frame, 130, f"DROWSY PENALTY // {ctx['drowsy_delay']}s", ctx["drowsy_acc"], ctx["drowsy_delay"], COL_AMBER)
        self._draw_bar(frame, 164, f"PHONE PENALTY // {ctx['phone_delay']}s", ctx["phone_acc"], ctx["phone_delay"], COL_CORAL)

        # Compact bottom-left telemetry lines
        base_y = 524
        self._draw_text(frame, "SYSTEM TELEMETRY", (15, base_y), 0.44, COL_CYAN, 1)
        ratio_col = COL_GREEN if ctx["slouch_ratio"] > 0.70 else COL_CORAL
        self._draw_text(frame, f"Spine Ratio: {ctx['slouch_ratio']:.2f}", (15, base_y + 18), 0.43, ratio_col, 1)
        uplink_txt = "AWS IoT + LAN UDP" if ctx["aws_connected"] else "LAN UDP ONLY (OFFLINE)"
        uplink_col = COL_GREEN if ctx["aws_connected"] else COL_CORAL
        self._draw_text(frame, f"Uplink: {uplink_txt}", (15, base_y + 36), 0.43, uplink_col, 1)
        self._draw_text(
            frame,
            f"Pub/Ack/Pend: {ctx['pub_accepted']}/{ctx['pub_acked']}/{ctx['batches_pending']} | Coal: {ctx['coalesced']}",
            (15, base_y + 54),
            0.40,
            COL_LIGHT,
            1,
        )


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
    hud = DeskBotOpenHudRenderer()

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

        cap.set(cv2.CAP_PROP_FRAME_WIDTH, 800)
        cap.set(cv2.CAP_PROP_FRAME_HEIGHT, 600)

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

        last_published_state = None
        last_published_score = -1
        last_cloud_publish_mono = 0.0
        last_udp_broadcast_mono = 0.0

        smoothed_landmarks = {}
        smoothed_bbox = None
        target_landmarks = None
        target_bbox = None

        print("[HUD] Starting DeskBot Cyber-HUD v3.5...")

        while state["running"]:
            flush_acked_rows_on_main_thread()

            ret, frame = cap.read()
            if not ret or frame is None:
                print("[CAMERA WARNING] Frame read failed.")
                break

            frame = cv2.resize(frame, (800, 600))
            frame = cv2.flip(frame, 1)
            h, w, _ = frame.shape

            now_mono = time.monotonic()
            delta_time = max(1e-4, now_mono - last_mono)
            last_mono = now_mono
            fps_smooth = fps_smooth * 0.85 + (1.0 / delta_time) * 0.15 if fps_smooth > 0 else (1.0 / delta_time)

            mp_ts_ms = max(last_mp_ts_ms + 1, int(now_mono * 1000))
            last_mp_ts_ms = mp_ts_ms
            frame_counter += 1

            if frame_counter % 3 == 0:
                pose_dt = max(1e-4, now_mono - last_pose_mono)
                obj_dt = max(1e-4, now_mono - last_obj_mono)
                face_dt = max(1e-4, now_mono - last_face_mono)

                rgb_frame = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
                mp_image = mp.Image(image_format=mp.ImageFormat.SRGB, data=rgb_frame)

                obj_result = object_detector.detect_for_video(mp_image, mp_ts_ms)
                last_obj_mono = now_mono
                if obj_result.detections:
                    bbox = obj_result.detections[0].bounding_box
                    target_bbox = [bbox.origin_x, bbox.origin_y, bbox.width, bbox.height]
                    phone_accumulated += obj_dt
                else:
                    target_bbox = None
                    phone_accumulated = max(0.0, phone_accumulated - obj_dt)

                face_result = face_landmarker.detect_for_video(mp_image, mp_ts_ms)
                last_face_mono = now_mono
                is_drowsy_frame = False
                if face_result.face_landmarks:
                    if calculate_ear(face_result.face_landmarks[0], w, h) < 0.22:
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
                enqueue_live_publish(AWS_LIVE_TOPIC, telemetry_payload)
                last_published_state = final_state
                last_published_score = live_focus_score
                last_cloud_publish_mono = now_mono

            if target_landmarks:
                for idx in [0, 11, 12, 13, 14, 15, 16]:
                    lm_pt = target_landmarks[idx]
                    if lm_pt.visibility > 0.5:
                        tx, ty = int(lm_pt.x * w), int(lm_pt.y * h)
                        if idx not in smoothed_landmarks:
                            smoothed_landmarks[idx] = [float(tx), float(ty)]
                        else:
                            smoothed_landmarks[idx][0] += (tx - smoothed_landmarks[idx][0]) * 0.4
                            smoothed_landmarks[idx][1] += (ty - smoothed_landmarks[idx][1]) * 0.4
                    elif idx in smoothed_landmarks:
                        del smoothed_landmarks[idx]
            else:
                smoothed_landmarks.clear()

            if target_bbox:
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

            hud.render(
                frame,
                {
                    "operator": state["current_user"],
                    "final_state": final_state,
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
                    "coalesced": live_updates_coalesced,
                    "fps": fps_smooth,
                    "smoothed_landmarks": smoothed_landmarks,
                    "smoothed_bbox": smoothed_bbox,
                },
            )

            cv2.imshow(WINDOW_TITLE, frame)
            key = cv2.waitKey(1) & 0xFF
            if key == ord("q"):
                state["running"] = False
                break

            try:
                if cv2.getWindowProperty(WINDOW_TITLE, cv2.WND_PROP_VISIBLE) < 1:
                    state["running"] = False
                    break
            except Exception:
                state["running"] = False
                break

    finally:
        state["running"] = False
        if aws_thread.is_alive():
            aws_thread.join(timeout=1.5)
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