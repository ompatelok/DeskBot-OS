package com.deskbot.os

import android.content.Context
import android.util.Log
import com.amazonaws.auth.CognitoCachingCredentialsProvider
import com.amazonaws.mobileconnectors.iot.AWSIotMqttClientStatusCallback
import com.amazonaws.mobileconnectors.iot.AWSIotMqttClientStatusCallback.AWSIotMqttClientStatus
import com.amazonaws.mobileconnectors.iot.AWSIotMqttManager
import com.amazonaws.mobileconnectors.iot.AWSIotMqttQos
import com.amazonaws.regions.Regions
import com.deskbot.os.data.AiSessionLogEntity
import com.deskbot.os.data.DeskBotDatabase
import com.deskbot.os.data.PendingOperationEntity
import com.deskbot.os.data.PostureEntity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class ConnectionState {
    CONNECTED,
    STANDALONE,
    RECONNECTING
}

data class PendingMqttMessage(
    val topic: String,
    val payload: String,
    val qos: AWSIotMqttQos,
    val enqueuedElapsedMs: Long = android.os.SystemClock.elapsedRealtime()
)

data class DeviceHeartbeat(
    val fwVersion: String = "4.5",
    val batteryPct: Int = -1,
    val batCalibrated: Boolean = false,
    val usbPowered: Boolean = false,
    val rssi: Int = 0,
    val isDnd: Boolean = false,
    val buzzerEnabled: Boolean = true,
    val otaState: String = "idle",
    val updState: String = "idle",
    val updPct: Int = 0,
    val deviceIp: String = "OFFLINE",
    val lastSeenMs: Long = System.currentTimeMillis()
)

data class OtaStatusSnapshot(
    val state: String = "idle",
    val pct: Int = 0,
    val fwVersion: String = "",
    val err: String = "",
    val requestId: String = ""
)

data class HudStateSnapshot(
    val version: String = "",
    val build: Int = 0,
    val updStatus: String = "offline",
    val online: Boolean = false
)

data class AiDelaysSnapshot(
    val deviceId: String = "DeskBot_Unit_01",
    val slouchDelay: Int = 5,
    val drowsyDelay: Int = 3,
    val phoneDelay: Int = 10,
    val pcOnline: Boolean = false,
    val syncStatus: String = "IDLE",
    val lastRequestId: String = ""
)

object AnalyticsSyncHelper {
    fun normalizeUtcTimestampMs(raw: Any?): Long {
        when (raw) {
            is Number -> {
                val v = raw.toLong()
                return if (v < 10_000_000_000L) v * 1000L else v
            }
            is String -> {
                val trimmed = raw.trim()
                trimmed.toLongOrNull()?.let { v ->
                    return if (v < 10_000_000_000L) v * 1000L else v
                }
                val patterns = listOf(
                    "yyyy-MM-dd HH:mm:ss",
                    "yyyy-MM-dd'T'HH:mm:ss'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                    "yyyy-MM-dd'T'HH:mm:ss"
                )
                for (p in patterns) {
                    try {
                        val sdf = SimpleDateFormat(p, Locale.US).apply {
                            timeZone = TimeZone.getTimeZone("UTC")
                        }
                        val parsed = sdf.parse(trimmed)
                        if (parsed != null) return parsed.time
                    } catch (_: Exception) {}
                }
            }
        }
        return System.currentTimeMillis()
    }

    fun buildAiDelaysSetPayload(
        deviceId: String,
        requestId: String,
        slouchDelay: Int,
        drowsyDelay: Int,
        phoneDelay: Int
    ): String {
        val delaysObj = JSONObject().apply {
            put("slouch_delay", slouchDelay.coerceIn(1, 300))
            put("drowsy_delay", drowsyDelay.coerceIn(1, 300))
            put("phone_delay", phoneDelay.coerceIn(1, 300))
        }
        return JSONObject().apply {
            put("device", deviceId)
            put("requestId", requestId)
            put("schemaVersion", 1)
            put("ai_delays", delaysObj)
        }.toString()
    }

    fun buildOtaTriggerPayload(requestId: String, url: String, tsSec: Long): String {
        return JSONObject().apply {
            put("requestId", requestId)
            put("url", url)
            put("ts", tsSec)
        }.toString()
    }

    fun buildHudUpdateCmdPayload(url: String = "", version: String = "", sha256: String = ""): String {
        return JSONObject().apply {
            put("cmd", "update")
            if (url.isNotBlank()) put("url", url)
            if (version.isNotBlank()) put("version", version)
            if (sha256.isNotBlank()) put("sha256", sha256)
        }.toString()
    }
}

class MqttManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private var managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database = DeskBotDatabase.getDatabase(appContext)
    private val postureDao = database.postureDao()

    private val _connectionState = MutableStateFlow(ConnectionState.STANDALONE)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _posture = MutableStateFlow("Good Posture")
    val posture: StateFlow<String> = _posture.asStateFlow()

    private val _focusScore = MutableStateFlow(100)
    val focusScore: StateFlow<Int> = _focusScore.asStateFlow()

    private val _isDndActive = MutableStateFlow(false)
    val isDndActive: StateFlow<Boolean> = _isDndActive.asStateFlow()

    private val _hydrationStreak = MutableStateFlow(0)
    val hydrationStreak: StateFlow<Int> = _hydrationStreak.asStateFlow()

    private val _waterCountToday = MutableStateFlow(0)
    val waterCountToday: StateFlow<Int> = _waterCountToday.asStateFlow()

    private val _deviceHeartbeat = MutableStateFlow<DeviceHeartbeat?>(null)
    val deviceHeartbeat: StateFlow<DeviceHeartbeat?> = _deviceHeartbeat.asStateFlow()

    private val _offlineQueueSize = MutableStateFlow(0)
    val offlineQueueSize: StateFlow<Int> = _offlineQueueSize.asStateFlow()

    private val _transportLabel = MutableStateFlow("OFFLINE")
    val transportLabel: StateFlow<String> = _transportLabel.asStateFlow()

    private val _transportLatencyMs = MutableStateFlow(-1L)
    val transportLatencyMs: StateFlow<Long> = _transportLatencyMs.asStateFlow()

    private val _aiDelaysState = MutableStateFlow(AiDelaysSnapshot())
    val aiDelaysState: StateFlow<AiDelaysSnapshot> = _aiDelaysState.asStateFlow()

    private val _otaStatusState = MutableStateFlow(OtaStatusSnapshot())
    val otaStatusState: StateFlow<OtaStatusSnapshot> = _otaStatusState.asStateFlow()

    private val _hudState = MutableStateFlow(HudStateSnapshot())
    val hudState: StateFlow<HudStateSnapshot> = _hudState.asStateFlow()

    private var publishTimestampMs = 0L

    private var mqttClient: AWSIotMqttManager? = null

    // Unique session ID per runtime instance eliminates AWS IoT Core socket collisions completely
    private var currentClientId = "DeskBot_Android_" + UUID.randomUUID().toString().replace("-", "").take(12)

    @Volatile
    private var isBrokerConnected = false
    @Volatile
    private var isConnecting = false
    private val isSubscribed = AtomicBoolean(false)

    private val lastPacketTimestamp = AtomicLong(0L)
    private var watchdogJob: Job? = null
    private var subscriptionJob: Job? = null
    private var lastDbInsertTime = 0L
    private var lastReconnectAttemptTime = 0L

    // Bounded ~100 item in-memory queue to prevent silent message drops when disconnected
    private val offlineQueue = ConcurrentLinkedQueue<PendingMqttMessage>()
    private val maxQueueSize = 100

    @Volatile
    private var rawUnderlyingState: ConnectionState = ConnectionState.STANDALONE
    private var candidateState: ConnectionState? = null
    private var candidateHoldCycles: Int = 0
    private var lastLoggedRawState: ConnectionState? = null

    // Live Anti-Backlog tracking to prevent spamming and eliminate backlog queues
    private var lastLiveNotifDispatchTime = 0L
    private var lastLiveNotifSender = ""
    private var lastLiveNotifMsg = ""

    companion object {
        private const val TAG = "DeskBotMqtt"
        private const val IOT_ENDPOINT = "a21v06g95kktaa-ats.iot.us-east-1.amazonaws.com"
        private const val IDENTITY_POOL_ID = "us-east-1:48245b37-8f77-4002-b31d-a2c09e59ca08"
        private val REGION = Regions.US_EAST_1

        const val TOPIC_POSTURE_LIVE = "deskbot/posture/live"
        const val TOPIC_NOTIF_STREAM = "deskbot/notifications/stream"
        const val TOPIC_DND_SETTINGS = "deskbot/settings/dnd"
        const val TOPIC_INTERVAL_SETTINGS = "deskbot/settings/intervals"
        const val TOPIC_DEVICE_CMD = "deskbot/device/cmd"
        const val TOPIC_TASKS_SYNC = "deskbot/tasks/sync"
        const val TOPIC_TIMETABLE_SYNC = "deskbot/timetable/sync"
        const val TOPIC_WATER_ACK = "deskbot/device/water_ack"
        const val TOPIC_TOUCH_WATER_ACK = "deskbot/touch/water_ack"
        const val TOPIC_DEVICE_STATE = "deskbot/device/state"
        const val TOPIC_DEVICE_EVENTS = "deskbot/device/events"
        const val TOPIC_ANALYTICS_SYNC = "deskbot/analytics/sync"
        const val TOPIC_AI_DELAYS_SET = "deskbot/ai/delays/set"
        const val TOPIC_AI_DELAYS_ACK = "deskbot/ai/delays/ack"
        const val TOPIC_AI_DELAYS_STATE = "deskbot/ai/delays/state"
        const val TOPIC_OTA_TRIGGER = "deskbot/ota/trigger"
        const val TOPIC_OTA_STATUS = "deskbot/ota/status"
        const val TOPIC_HUD_STATE = "deskbot/hud/state"
        const val TOPIC_HUD_CMD = "deskbot/hud/cmd"

        private const val PACKET_TIMEOUT_WINDOW_MS = 15000L
        private const val WATCHDOG_INTERVAL_MS = 2000L
        private const val REQUIRED_CONSECUTIVE_CYCLES = 3

        @Volatile
        private var INSTANCE: MqttManager? = null

        fun getInstance(context: Context): MqttManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MqttManager(context).also { INSTANCE = it }
            }
        }
    }

    @Synchronized
    fun connect() {
        if (isConnecting || isBrokerConnected) {
            Log.d(TAG, "Connection attempt skipped: isConnecting=$isConnecting, isBrokerConnected=$isBrokerConnected")
            return
        }
        isConnecting = true

        if (!managerScope.isActive) {
            managerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }

        startPassiveWatchdogLoop()
        refreshHydrationStreak()

        managerScope.launch {
            try {
                val credentialsProvider = CognitoCachingCredentialsProvider(
                    appContext,
                    IDENTITY_POOL_ID,
                    REGION
                )

                if (mqttClient != null) {
                    try {
                        mqttClient?.disconnect()
                    } catch (_: Exception) {}
                    mqttClient = null
                }

                currentClientId = "DeskBot_Android_" + UUID.randomUUID().toString().replace("-", "").take(12)
                val client = AWSIotMqttManager(currentClientId, IOT_ENDPOINT).apply {
                    isAutoReconnect = true
                    keepAlive = 60
                }
                mqttClient = client

                client.connect(credentialsProvider, AWSIotMqttClientStatusCallback { status, throwable ->
                    managerScope.launch {
                        Log.i(TAG, "MQTT Status Update: $status | Error: ${throwable?.message}")
                        when (status) {
                            AWSIotMqttClientStatus.Connected -> {
                                isBrokerConnected = true
                                isConnecting = false
                                subscribeToTelemetry()
                                drainOfflineQueue()
                                evaluateWatchdogTick()
                            }
                            AWSIotMqttClientStatus.Reconnecting -> {
                                isBrokerConnected = false
                                isConnecting = true
                                isSubscribed.set(false)
                                subscriptionJob?.cancel()
                                evaluateWatchdogTick()
                            }
                            AWSIotMqttClientStatus.ConnectionLost -> {
                                isBrokerConnected = false
                                isConnecting = false
                                isSubscribed.set(false)
                                subscriptionJob?.cancel()
                                evaluateWatchdogTick()
                            }
                            else -> {
                                if (!isBrokerConnected) {
                                    isConnecting = false
                                    isSubscribed.set(false)
                                    subscriptionJob?.cancel()
                                    evaluateWatchdogTick()
                                }
                            }
                        }
                    }
                })
            } catch (e: Exception) {
                Log.e(TAG, "Connect error: ${e.message}", e)
                isBrokerConnected = false
                isConnecting = false
                isSubscribed.set(false)
                subscriptionJob?.cancel()
                evaluateWatchdogTick()
            }
        }
    }

    private fun subscribeToTelemetry() {
        if (!isBrokerConnected || isSubscribed.get()) return

        subscriptionJob?.cancel()
        subscriptionJob = managerScope.launch {
            delay(300L)
            if (!isBrokerConnected || isSubscribed.get()) return@launch

            val listener = { topic: String, data: ByteArray ->
                try {
                    val payload = String(data, Charsets.UTF_8)
                    val now = System.currentTimeMillis()
                    lastPacketTimestamp.set(now)

                    val json = JSONObject(payload)
                    val postureStr = when {
                        json.has("posture") -> json.optString("posture")
                        json.has("state") -> json.optString("state")
                        else -> "Good Posture"
                    }

                    val scoreVal = when {
                        json.has("focus_score") -> json.optInt("focus_score", 100)
                        json.has("focusScore") -> json.optInt("focusScore", 100)
                        json.has("score") -> json.optInt("score", 100)
                        else -> 100
                    }.coerceIn(0, 100)

                    _posture.value = postureStr
                    _focusScore.value = scoreVal

                    evaluateWatchdogTick()

                    if (now - lastDbInsertTime >= 2000L) {
                        lastDbInsertTime = now
                        managerScope.launch {
                            try {
                                postureDao.insertLog(
                                    PostureEntity(
                                        timestamp = now,
                                        state = postureStr,
                                        focusScore = scoreVal
                                    )
                                )
                            } catch (e: Exception) {
                                Log.e(TAG, "Error inserting posture log", e)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error parsing telemetry packet", e)
                }
            }

            val waterAckListener = { topic: String, data: ByteArray ->
                try {
                    val payload = String(data, Charsets.UTF_8)
                    Log.i(TAG, "Received hardware water ack event on $topic: $payload")
                    recordWaterIntake(fromHardware = true)
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling water ack packet", e)
                }
            }

            val deviceStateListener = { topic: String, data: ByteArray ->
                try {
                    val payload = String(data, Charsets.UTF_8)
                    val json = JSONObject(payload)
                    val fw = json.optString("fw", json.optString("version", "4.5"))
                    val bat = json.optInt("bat", json.optInt("batteryPct", -1))
                    val batCalibrated = json.optBoolean("batCalibrated", false)
                    val usb = json.optBoolean("usb", false)
                    val rssi = json.optInt("rssi", 0)
                    val dnd = json.optBoolean("dnd", _isDndActive.value)
                    val buzzer = json.optBoolean("buzzer", true)
                    val otaState = json.optString("ota", "idle")
                    val updObj = json.optJSONObject("upd")
                    val updState = updObj?.optString("s", "idle") ?: "idle"
                    val updPct = updObj?.optInt("pct", 0) ?: 0
                    val deviceIp = json.optString("ip", "OFFLINE")
                    _isDndActive.value = dnd
                    _deviceHeartbeat.value = DeviceHeartbeat(
                        fwVersion = fw,
                        batteryPct = bat,
                        batCalibrated = batCalibrated,
                        usbPowered = usb,
                        rssi = rssi,
                        isDnd = dnd,
                        buzzerEnabled = buzzer,
                        otaState = otaState,
                        updState = updState,
                        updPct = updPct,
                        deviceIp = deviceIp,
                        lastSeenMs = System.currentTimeMillis()
                    )
                    Log.i(TAG, "Received device state heartbeat on $topic: fw=$fw rssi=$rssi bat=$bat (calibrated=$batCalibrated) ota=$otaState ip=$deviceIp")
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling device state packet", e)
                }
            }

            val analyticsSyncListener = { _: String, data: ByteArray ->
                managerScope.launch {
                    try {
                        val json = JSONObject(String(data, Charsets.UTF_8))
                        val deviceId = json.optString("device", "DeskBot_Unit_01")
                        val records = json.optJSONArray("records") ?: return@launch
                        val profileDao = database.profileDao()
                        val aiDao = database.aiSessionLogDao()
                        val receivedAt = System.currentTimeMillis()
                        val toInsert = mutableListOf<AiSessionLogEntity>()

                        for (i in 0 until records.length()) {
                            val rec = records.optJSONObject(i) ?: continue
                            val sourceRecordId = rec.optLong("id", -1L)
                            if (sourceRecordId < 0L) continue
                            val operatorName = rec.optString("user", "").trim()
                            val aiState = rec.optString("state", "UNKNOWN")
                            val eventTimeUtc = AnalyticsSyncHelper.normalizeUtcTimestampMs(rec.opt("time"))
                            val matchedProfileId = if (operatorName.isNotBlank()) {
                                profileDao.findProfileIdByName(operatorName)
                                    ?: profileDao.findProfileIdByAlias(operatorName)
                            } else {
                                null
                            }
                            toInsert.add(
                                AiSessionLogEntity(
                                    deviceId = deviceId,
                                    sourceRecordId = sourceRecordId,
                                    profileId = matchedProfileId,
                                    operatorName = operatorName.ifBlank { "Unassigned" },
                                    eventTimeUtc = eventTimeUtc,
                                    aiState = aiState,
                                    receivedAtUtc = receivedAt
                                )
                            )
                        }

                        if (toInsert.isNotEmpty()) {
                            database.runInTransaction {
                                kotlinx.coroutines.runBlocking {
                                    aiDao.insertAllIgnore(toInsert)
                                }
                            }
                            Log.i(TAG, "Ingested ${toInsert.size} records from $TOPIC_ANALYTICS_SYNC")
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Error ingesting $TOPIC_ANALYTICS_SYNC", e)
                    }
                }
                Unit
            }

            val aiDelaysStateListener = { topic: String, data: ByteArray ->
                try {
                    val json = JSONObject(String(data, Charsets.UTF_8))
                    val delays = json.optJSONObject("ai_delays") ?: json
                    val deviceId = json.optString("device", _aiDelaysState.value.deviceId)
                    val slouch = delays.optInt("slouch_delay", _aiDelaysState.value.slouchDelay).coerceIn(1, 300)
                    val drowsy = delays.optInt("drowsy_delay", _aiDelaysState.value.drowsyDelay).coerceIn(1, 300)
                    val phone = delays.optInt("phone_delay", _aiDelaysState.value.phoneDelay).coerceIn(1, 300)
                    val reqId = json.optString("requestId", "")
                    val status = if (topic == TOPIC_AI_DELAYS_ACK) {
                        json.optString("status", "applied").uppercase()
                    } else {
                        "SYNCED"
                    }
                    _aiDelaysState.value = _aiDelaysState.value.copy(
                        deviceId = deviceId,
                        slouchDelay = slouch,
                        drowsyDelay = drowsy,
                        phoneDelay = phone,
                        pcOnline = true,
                        syncStatus = status,
                        lastRequestId = reqId
                    )
                    if (topic == TOPIC_AI_DELAYS_ACK && reqId.isNotBlank()) {
                        managerScope.launch {
                            database.pendingOperationDao().deleteById(reqId)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling $topic", e)
                }
            }

            val otaStatusListener = { _: String, data: ByteArray ->
                try {
                    val json = JSONObject(String(data, Charsets.UTF_8))
                    _otaStatusState.value = OtaStatusSnapshot(
                        state = json.optString("s", "idle"),
                        pct = json.optInt("pct", 0),
                        fwVersion = json.optString("fw", ""),
                        err = json.optString("err", ""),
                        requestId = json.optString("requestId", "")
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling $TOPIC_OTA_STATUS", e)
                }
            }

            val hudStateListener = { _: String, data: ByteArray ->
                try {
                    val json = JSONObject(String(data, Charsets.UTF_8))
                    _hudState.value = HudStateSnapshot(
                        version = json.optString("version", ""),
                        build = json.optInt("build", 0),
                        updStatus = json.optString("upd_status", "idle"),
                        online = true
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Error handling $TOPIC_HUD_STATE", e)
                }
            }

            try {
                // Subscribe strictly to TOPIC_POSTURE_LIVE to avoid duplicate delivery from catch-all
                mqttClient?.subscribeToTopic(TOPIC_POSTURE_LIVE, AWSIotMqttQos.QOS0) { t, d -> listener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_WATER_ACK, AWSIotMqttQos.QOS1) { t, d -> waterAckListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_TOUCH_WATER_ACK, AWSIotMqttQos.QOS1) { t, d -> waterAckListener(t, d) }
                mqttClient?.subscribeToTopic("deskbot/action", AWSIotMqttQos.QOS1) { t, d -> waterAckListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_DEVICE_STATE, AWSIotMqttQos.QOS0) { t, d -> deviceStateListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_DEVICE_EVENTS, AWSIotMqttQos.QOS0) { t, d ->
                    Log.d(TAG, "Received device event on $t: ${String(d, Charsets.UTF_8)}")
                }
                mqttClient?.subscribeToTopic(TOPIC_ANALYTICS_SYNC, AWSIotMqttQos.QOS1) { t, d -> analyticsSyncListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_AI_DELAYS_ACK, AWSIotMqttQos.QOS1) { t, d -> aiDelaysStateListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_AI_DELAYS_STATE, AWSIotMqttQos.QOS1) { t, d -> aiDelaysStateListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_OTA_STATUS, AWSIotMqttQos.QOS1) { t, d -> otaStatusListener(t, d) }
                mqttClient?.subscribeToTopic(TOPIC_HUD_STATE, AWSIotMqttQos.QOS1) { t, d -> hudStateListener(t, d) }
                isSubscribed.set(true)
                Log.i(TAG, "Subscribed successfully to $TOPIC_POSTURE_LIVE, $TOPIC_WATER_ACK, $TOPIC_DEVICE_STATE, $TOPIC_ANALYTICS_SYNC, $TOPIC_AI_DELAYS_STATE")
            } catch (e: Exception) {
                isSubscribed.set(false)
                Log.w(TAG, "Subscription attempt deferred: ${e.message}")
            }
        }
    }

    private fun evaluateWatchdogTick() {
        // 1. Determine instantaneous raw candidate state directly from broker transport status
        val instantaneousRaw: ConnectionState = when {
            !isBrokerConnected && isConnecting -> ConnectionState.RECONNECTING
            !isBrokerConnected -> ConnectionState.STANDALONE
            else -> ConnectionState.CONNECTED
        }

        if (instantaneousRaw != lastLoggedRawState) {
            Log.d(TAG, "Raw connection state change: $lastLoggedRawState -> $instantaneousRaw (Exposed UI: ${_connectionState.value})")
            lastLoggedRawState = instantaneousRaw
        }
        rawUnderlyingState = instantaneousRaw

        // 2. Debounce / Hysteresis: require stable hold across check cycles before exposing to UI
        val currentlyExposed = _connectionState.value
        if (instantaneousRaw == currentlyExposed) {
            if (candidateState != null) {
                Log.d(TAG, "Candidate transition reset: raw state returned to current UI state ($currentlyExposed)")
                candidateState = null
                candidateHoldCycles = 0
            }
        } else {
            if (instantaneousRaw == candidateState) {
                candidateHoldCycles++
            } else {
                candidateState = instantaneousRaw
                candidateHoldCycles = 1
            }

            // Require 1 cycle for CONNECTED (instant lock-on ~2s), 2 cycles for STANDALONE/RECONNECTING to avoid flicker
            val requiredCycles = if (instantaneousRaw == ConnectionState.CONNECTED) 1 else 2
            Log.d(TAG, "Candidate state $instantaneousRaw holding cycle $candidateHoldCycles of $requiredCycles (Current UI: $currentlyExposed)")

            if (candidateHoldCycles >= requiredCycles) {
                Log.i(TAG, "Watchdog Debounce: Committing ConnectionState $currentlyExposed -> $instantaneousRaw (held steadily for $candidateHoldCycles cycles)")
                _connectionState.value = instantaneousRaw
                candidateState = null
                candidateHoldCycles = 0
            }
        }

        _transportLabel.value = when (_connectionState.value) {
            ConnectionState.CONNECTED -> "AWS 8883"
            ConnectionState.RECONNECTING -> "RECONNECTING"
            else -> "OFFLINE"
        }
    }

    private fun startPassiveWatchdogLoop() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = managerScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                evaluateWatchdogTick()

                // Auto-reconnect watchdog: If disconnected and not currently attempting to connect, auto-trigger connect()
                if (!isBrokerConnected && !isConnecting) {
                    val now = System.currentTimeMillis()
                    if (now - lastReconnectAttemptTime >= 8000L) {
                        lastReconnectAttemptTime = now
                        Log.i(TAG, "Watchdog: Standalone detected, attempting auto-reconnect to AWS IoT...")
                        connect()
                    }
                }
            }
        }
    }

    private fun enqueueOrPublish(topic: String, payload: String, qos: AWSIotMqttQos) {
        if (!isBrokerConnected) {
            while (offlineQueue.size >= maxQueueSize) {
                offlineQueue.poll()
            }
            offlineQueue.offer(PendingMqttMessage(topic, payload, qos))
            _offlineQueueSize.value = offlineQueue.size
            Log.d(TAG, "Offline: message enqueued for $topic (queue size: ${offlineQueue.size})")
            return
        }

        managerScope.launch {
            try {
                mqttClient?.publishString(payload, topic, qos)
                Log.d(TAG, "Published to $topic: $payload")
            } catch (e: Exception) {
                Log.e(TAG, "Publish error to $topic: ${e.message}", e)
                while (offlineQueue.size >= maxQueueSize) {
                    offlineQueue.poll()
                }
                offlineQueue.offer(PendingMqttMessage(topic, payload, qos))
                _offlineQueueSize.value = offlineQueue.size
            }
        }
    }

    private fun drainOfflineQueue() {
        val nowElapsedMs = android.os.SystemClock.elapsedRealtime()
        if (offlineQueue.isNotEmpty()) {
            Log.i(TAG, "Draining ${offlineQueue.size} offline queued messages...")
        }
        managerScope.launch {
            while (isBrokerConnected && offlineQueue.isNotEmpty()) {
                val item = offlineQueue.poll() ?: break
                _offlineQueueSize.value = offlineQueue.size
                if (FirmwareContract.shouldDropExpiredOfflineItem(item.topic, item.enqueuedElapsedMs, nowElapsedMs)) {
                    Log.w(TAG, "Dropping expired offline queued message for ${item.topic}")
                    continue
                }
                try {
                    mqttClient?.publishString(item.payload, item.topic, item.qos)
                    Log.d(TAG, "Drained message to ${item.topic}")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to drain message to ${item.topic}", e)
                    offlineQueue.offer(item)
                    _offlineQueueSize.value = offlineQueue.size
                    break
                }
            }
            _offlineQueueSize.value = offlineQueue.size

            // Always flush durable pending operations (e.g., AI delay updates queued offline)
            val pendingDao = database.pendingOperationDao()
            val durableOps = pendingDao.getPendingSync()
            for (op in durableOps) {
                if (!isBrokerConnected) break
                try {
                    mqttClient?.publishString(op.payload, op.topic, AWSIotMqttQos.QOS1)
                    pendingDao.deleteById(op.operationId)
                    Log.i(TAG, "Flushed durable pending op ${op.operationId} to ${op.topic}")
                } catch (e: Exception) {
                    pendingDao.updateStatus(op.operationId, "PENDING")
                    Log.w(TAG, "Deferred durable op ${op.operationId}: ${e.message}")
                    break
                }
            }
        }
    }

    fun publishAiDelaysSet(
        slouchDelay: Int,
        drowsyDelay: Int,
        phoneDelay: Int,
        deviceId: String = _aiDelaysState.value.deviceId
    ) {
        val requestId = UUID.randomUUID().toString()
        val payload = AnalyticsSyncHelper.buildAiDelaysSetPayload(
            deviceId = deviceId,
            requestId = requestId,
            slouchDelay = slouchDelay,
            drowsyDelay = drowsyDelay,
            phoneDelay = phoneDelay
        )
        _aiDelaysState.value = _aiDelaysState.value.copy(
            slouchDelay = slouchDelay.coerceIn(1, 300),
            drowsyDelay = drowsyDelay.coerceIn(1, 300),
            phoneDelay = phoneDelay.coerceIn(1, 300),
            syncStatus = if (isBrokerConnected) "APPLYING..." else "QUEUED (OFFLINE)",
            lastRequestId = requestId
        )

        managerScope.launch {
            val op = PendingOperationEntity(
                operationId = requestId,
                deviceId = deviceId,
                topic = TOPIC_AI_DELAYS_SET,
                payload = payload
            )
            database.pendingOperationDao().upsert(op)
            if (isBrokerConnected) {
                try {
                    mqttClient?.publishString(payload, TOPIC_AI_DELAYS_SET, AWSIotMqttQos.QOS1)
                    Log.i(TAG, "Published $TOPIC_AI_DELAYS_SET ($requestId)")
                } catch (e: Exception) {
                    Log.w(TAG, "Queued $TOPIC_AI_DELAYS_SET for retry: ${e.message}")
                }
            }
        }
    }

    @Deprecated("Use publishLiveNotification() (QoS 0, anti-backlog). QoS 1 notification queueing is disabled.")
    fun publishNotification(payload: String) {
        Log.w(TAG, "[Live Anti-Backlog] Blocked deprecated QoS 1 publishNotification() call (${payload.length} chars). Use publishLiveNotification().")
    }

    /**
     * Live Anti-Backlog Dispatcher for notifications.
     * Conforms strictly to ESP8266 DeskBot v4.5 firmware contract:
     * - Topic: deskbot/notifications/stream
     * - QoS: 0 (AWSIotMqttQos.QOS0)
     * - retain: false
     * - Anti-Backlog: If broker is not connected, drops immediately without offline queueing.
     * - Rate-limiting: Drops dispatches within 2500ms.
     * - Deduplication: Drops identical sender + msg within 4000ms (matching firmware NOTIF_DEDUPE_MS).
     */
    fun publishLiveNotification(
        source: String,
        sender: String,
        msg: String,
        ts: Long = System.currentTimeMillis() / 1000L,
        eventTimeMs: Long = ts * 1000L
    ): Boolean {
        val now = System.currentTimeMillis()

        // Freshness gate (early): never queue/publish stale events (Doze-delayed, backlog, etc.)
        if (!FirmwareContract.isFresh(eventTimeMs, now)) {
            Log.w(TAG, "[Live Anti-Backlog] Dropping stale notification for '$sender' (age>${FirmwareContract.MAX_NOTIF_AGE_S}s)")
            return false
        }

        if (!isBrokerConnected) {
            Log.w(TAG, "[Live Anti-Backlog] Dropping notification for '$sender' (Broker not connected)")
            return false
        }

        if (now - lastLiveNotifDispatchTime < 2500L) {
            Log.w(TAG, "[Live Anti-Backlog] Rate-limiting notification for '$sender' (Dispatched too recently)")
            return false
        }

        if (now - lastLiveNotifDispatchTime < 4000L && sender == lastLiveNotifSender && msg == lastLiveNotifMsg) {
            Log.d(TAG, "[Live Anti-Backlog] Dropping duplicate notification for '$sender'")
            return false
        }

        // Re-check freshness immediately before publish (final gate)
        val publishNow = System.currentTimeMillis()
        val payload = FirmwareContract.buildNotificationPayload(
            source = com.deskbot.os.util.AsciiSanitizer.sanitize(source, 11, "WhatsApp"),
            sender = com.deskbot.os.util.AsciiSanitizer.sanitizeSender(sender),
            msg = com.deskbot.os.util.AsciiSanitizer.sanitizeMessage(msg),
            eventTimeMs = eventTimeMs,
            nowMs = publishNow
        )
        if (payload == null) {
            Log.w(TAG, "[Live Anti-Backlog] Dropping expired notification for '$sender' right before publish")
            return false
        }

        lastLiveNotifDispatchTime = now
        lastLiveNotifSender = sender
        lastLiveNotifMsg = msg

        managerScope.launch {
            try {
                publishTimestampMs = System.currentTimeMillis()
                mqttClient?.publishString(payload, TOPIC_NOTIF_STREAM, AWSIotMqttQos.QOS0)
                val latency = System.currentTimeMillis() - publishTimestampMs
                if (latency in 1..5000) _transportLatencyMs.value = latency
                Log.i(TAG, "[Live Anti-Backlog] Dispatched QoS 0 live alert -> $payload")
            } catch (e: Exception) {
                Log.e(TAG, "[Live Anti-Backlog] Publish error to $TOPIC_NOTIF_STREAM: ${e.message}", e)
            }
        }
        return true
    }

    /**
     * Lightweight listener liveness beacon: {"listener":true}. No message text, QoS 0, never queued.
     */
    fun publishListenerHeartbeat(): Boolean {
        if (!isBrokerConnected) return false
        val payload = FirmwareContract.listenerHeartbeatPayload()
        managerScope.launch {
            try {
                mqttClient?.publishString(payload, TOPIC_NOTIF_STREAM, AWSIotMqttQos.QOS0)
            } catch (e: Exception) {
                Log.e(TAG, "Listener heartbeat publish error: ${e.message}", e)
            }
        }
        return true
    }

    fun publishTimetableSync(timetablePayload: String) {
        enqueueOrPublish(TOPIC_TIMETABLE_SYNC, FirmwareContract.withRev(timetablePayload), AWSIotMqttQos.QOS1)
    }

    fun publishDND(enabled: Boolean) {
        _isDndActive.value = enabled
        val payload = "{\"dnd\":$enabled}"
        enqueueOrPublish(TOPIC_DND_SETTINGS, payload, AWSIotMqttQos.QOS1)
    }

    fun publishDeviceCmd(command: String) {
        val payload = "{\"cmd\":\"$command\"}"
        enqueueOrPublish(TOPIC_DEVICE_CMD, payload, AWSIotMqttQos.QOS1)
    }

    fun triggerOtaWindow() {
        publishDeviceCmd("ota")
    }

    fun triggerFirmwareHttpsOta(url: String) {
        val reqId = UUID.randomUUID().toString()
        val payload = AnalyticsSyncHelper.buildOtaTriggerPayload(
            requestId = reqId,
            url = url,
            tsSec = System.currentTimeMillis() / 1000L
        )
        _otaStatusState.value = OtaStatusSnapshot(state = "downloading", pct = 0, requestId = reqId)
        enqueueOrPublish(TOPIC_OTA_TRIGGER, payload, AWSIotMqttQos.QOS1)
    }

    fun triggerHudUpdate(url: String = "", version: String = "", sha256: String = "") {
        val payload = AnalyticsSyncHelper.buildHudUpdateCmdPayload(url, version, sha256)
        enqueueOrPublish(TOPIC_HUD_CMD, payload, AWSIotMqttQos.QOS1)
    }

    fun publishTaskSync(taskPayload: String) {
        enqueueOrPublish(TOPIC_TASKS_SYNC, FirmwareContract.withRev(taskPayload), AWSIotMqttQos.QOS1)
    }

    fun publishIntervals(eyeIntervalMin: Int, waterIntervalMin: Int, buzzerEnabled: Boolean) {
        try {
            val payload = JSONObject().apply {
                put("eyeIntervalMin", eyeIntervalMin)
                put("waterIntervalMin", waterIntervalMin)
                put("buzzerEnabled", buzzerEnabled)
                put("rev", FirmwareContract.nextRev())
            }.toString()
            enqueueOrPublish(TOPIC_INTERVAL_SETTINGS, payload, AWSIotMqttQos.QOS1)
        } catch (e: Exception) {
            Log.e(TAG, "Error serializing intervals payload", e)
        }
    }

    fun refreshHydrationStreak() {
        managerScope.launch {
            try {
                val db = DeskBotDatabase.getDatabase(appContext)
                val cal = java.util.Calendar.getInstance()
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
                cal.set(java.util.Calendar.MINUTE, 0)
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                val startOfDay = cal.timeInMillis

                val countToday = db.waterReminderDao().getCountAcknowledgedSince(startOfDay)
                _waterCountToday.value = countToday

                val allAck = db.waterReminderDao().getAllAcknowledged()
                val dayFormatter = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                val distinctDays = allAck.map { 
                    val t = if (it.acknowledgedTimestamp > 0) it.acknowledgedTimestamp else it.timestamp
                    dayFormatter.format(java.util.Date(t)) 
                }.distinct().toSet()

                var streak = 0
                val checkCal = java.util.Calendar.getInstance()
                val todayStr = dayFormatter.format(checkCal.time)
                if (distinctDays.contains(todayStr)) {
                    streak++
                    checkCal.add(java.util.Calendar.DAY_OF_YEAR, -1)
                } else {
                    checkCal.add(java.util.Calendar.DAY_OF_YEAR, -1)
                }

                while (distinctDays.contains(dayFormatter.format(checkCal.time))) {
                    streak++
                    checkCal.add(java.util.Calendar.DAY_OF_YEAR, -1)
                }

                _hydrationStreak.value = streak
                Log.d(TAG, "Refreshed Hydration Streak: $streak days, today: $countToday")
            } catch (e: Exception) {
                Log.e(TAG, "Error calculating hydration streak", e)
            }
        }
    }

    fun recordWaterIntake(fromHardware: Boolean = true) {
        managerScope.launch {
            try {
                val db = DeskBotDatabase.getDatabase(appContext)
                val now = System.currentTimeMillis()
                val updated = db.waterReminderDao().acknowledgeLatest(now)
                if (updated == 0) {
                    db.waterReminderDao().insertEvent(
                        com.deskbot.os.data.WaterReminderEvent(
                            timestamp = now,
                            isAcknowledged = true,
                            acknowledgedTimestamp = now
                        )
                    )
                }
                refreshHydrationStreak()

                val source = if (fromHardware) "Hardware Sensor" else "Companion HUD"
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                nm.cancel(com.deskbot.os.service.DeskBotReminderReceiver.NOTIF_ID_WATER)
                nm.cancel(com.deskbot.os.service.DeskBotReminderReceiver.NOTIF_ID_WATER + 10)

                // No phone notification when hardware handles it
                if (!fromHardware) {
                    val ackNotif = androidx.core.app.NotificationCompat.Builder(appContext, com.deskbot.os.service.DeskBotReminderReceiver.CHANNEL_ID)
                        .setSmallIcon(com.deskbot.os.R.drawable.ic_stat_deskbot)
                        .setContentTitle("Hydration Confirmed [Companion HUD]")
                        .setContentText("Intake logged! Streak: ${_hydrationStreak.value} days.")
                        .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                        .setAutoCancel(true)
                        .build()
                    nm.notify(com.deskbot.os.service.DeskBotReminderReceiver.NOTIF_ID_WATER + 10, ackNotif)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to record water intake", e)
            }
        }
    }

    fun disconnect() {
        managerScope.launch {
            try {
                mqttClient?.disconnect()
            } catch (e: Exception) {
                Log.e(TAG, "Disconnect error", e)
            }
            isBrokerConnected = false
            isConnecting = false
            isSubscribed.set(false)
            rawUnderlyingState = ConnectionState.STANDALONE
            candidateState = null
            candidateHoldCycles = 0
            _connectionState.value = ConnectionState.STANDALONE
            _transportLabel.value = "OFFLINE"
            _transportLatencyMs.value = -1L
        }
    }

    fun forceReconnect() {
        managerScope.launch {
            Log.i(TAG, "User requested Force Reconnect: resetting transport and reconnecting")
            try {
                mqttClient?.disconnect()
            } catch (e: Exception) {
                Log.e(TAG, "Error disconnecting during forceReconnect", e)
            }
            isBrokerConnected = false
            isConnecting = true
            isSubscribed.set(false)
            lastPacketTimestamp.set(0L)
            rawUnderlyingState = ConnectionState.RECONNECTING
            candidateState = null
            candidateHoldCycles = 0
            _connectionState.value = ConnectionState.RECONNECTING

            delay(600L)
            isConnecting = false
            connect()
        }
    }

    fun cleanup() {
        disconnect()
        watchdogJob?.cancel()
        managerScope.cancel()
        INSTANCE = null
    }
}

/**
 * Pure (Android/AWS-free) helpers for the ESP8266 v4.5 wire contract: monotonic `rev`,
 * notification freshness/id/ageS and the listener heartbeat. Unit-tested in FirmwareContractSyncTest.
 */
object FirmwareContract {
    const val MAX_NOTIF_AGE_S = 90L
    const val LABEL_MAX = 15
    const val MAX_NOTIF_JSON_BYTES = 255

    private val lastRev = AtomicLong(0L)
    private val eventSeq = AtomicLong(0L)

    /** Wall-clock seconds, forced strictly increasing across all state publishes. */
    fun nextRev(nowSec: Long = System.currentTimeMillis() / 1000L): Long =
        lastRev.updateAndGet { prev -> if (nowSec > prev) nowSec else prev + 1L }

    /** Adds "rev" to a tasks/timetable payload (clear payloads included). Returns input unchanged if not JSON. */
    fun withRev(payload: String, rev: Long = nextRev()): String = try {
        JSONObject(payload).apply { put("rev", rev) }.toString()
    } catch (_: Exception) {
        payload
    }

    fun ageSeconds(eventTimeMs: Long, nowMs: Long): Long =
        ((nowMs - eventTimeMs).coerceAtLeast(0L)) / 1000L

    /** Fresh iff ageS <= 90 (age measured in ms so a 90.9s event is never reported as fresh). */
    fun isFresh(eventTimeMs: Long, nowMs: Long): Boolean =
        (nowMs - eventTimeMs) <= MAX_NOTIF_AGE_S * 1000L

    fun newEventId(nowSec: Long = System.currentTimeMillis() / 1000L): String =
        nowSec.toString(36) + "-" + eventSeq.incrementAndGet().toString(36)

    /** Returns null when older than 90s or serialized UTF-8 JSON exceeds 255 bytes (ESP8266 buf[256]). */
    fun buildNotificationPayload(
        source: String,
        sender: String,
        msg: String,
        eventTimeMs: Long,
        nowMs: Long,
        id: String = newEventId(nowMs / 1000L)
    ): String? {
        if (!isFresh(eventTimeMs, nowMs)) return null
        val json = JSONObject().apply {
            put("id", id)
            put("source", source)
            put("sender", sender)
            put("msg", msg)
            put("ts", eventTimeMs / 1000L)
            put("ageS", ageSeconds(eventTimeMs, nowMs))
        }.toString()
        if (json.toByteArray(Charsets.UTF_8).size > MAX_NOTIF_JSON_BYTES) {
            return null
        }
        return json
    }

    fun listenerHeartbeatPayload(): String = JSONObject().apply { put("listener", true) }.toString()

    /**
     * Monotonic-clock stale-event expiry policy for offline queued MQTT items.
     * Uses elapsedRealtime() pairs so wall-clock/NTP jumps never drop valid state syncs.
     */
    fun shouldDropExpiredOfflineItem(
        topic: String,
        enqueuedElapsedMs: Long,
        nowElapsedMs: Long
    ): Boolean {
        val ageMs = (nowElapsedMs - enqueuedElapsedMs).coerceAtLeast(0L)
        return when (topic) {
            MqttManager.TOPIC_NOTIF_STREAM -> ageMs > MAX_NOTIF_AGE_S * 1000L
            MqttManager.TOPIC_DEVICE_CMD, MqttManager.TOPIC_OTA_TRIGGER -> ageMs > 120_000L
            else -> ageMs > 24L * 60L * 60L * 1000L
        }
    }
}

/** Trimmed, printable-ASCII, 1..15 char display label; falls back when empty. */
fun copyAsciiLabel(raw: String?, fallback: String): String {
    val cleaned = (raw ?: "").filter { it.code in 32..126 }.trim().take(FirmwareContract.LABEL_MAX).trim()
    return cleaned.ifEmpty { fallback.take(FirmwareContract.LABEL_MAX) }
}
