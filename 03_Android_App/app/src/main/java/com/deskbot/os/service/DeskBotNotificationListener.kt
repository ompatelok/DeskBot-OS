package com.deskbot.os.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.deskbot.os.MqttManager
import com.deskbot.os.data.AllowlistMode
import com.deskbot.os.data.ConsentManager
import com.deskbot.os.data.DeskBotDatabase
import com.deskbot.os.data.DiscoveredConversation
import com.deskbot.os.data.PatternMatchMode
import com.deskbot.os.data.SelectedConversation
import com.deskbot.os.util.AsciiSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Pure, unit-testable policy engine for evaluating WhatsApp notifications
 * against Play Store consent, Allowlist Mode (ONLY_MY_CHATS vs ALL_CHATS),
 * mute rules, custom nicknames, and message-hiding preferences.
 */
object NotificationBridgePolicy {

    sealed class Decision {
        data class Forward(
            val sender: String,
            val message: String,
            val matchedRuleId: Long? = null
        ) : Decision()

        data class RecordDiscovered(
            val conversationTitle: String
        ) : Decision()

        data class Drop(val reason: String) : Decision()
    }

    fun matchesRule(
        rule: SelectedConversation,
        conversationTitle: String,
        standardTitle: String
    ): Boolean {
        val pattern = rule.conversationTitle.trim()
        if (pattern.isEmpty()) return false

        return when (PatternMatchMode.fromDb(rule.matchType)) {
            PatternMatchMode.EXACT ->
                pattern.equals(conversationTitle, ignoreCase = true) ||
                    pattern.equals(standardTitle, ignoreCase = true)

            PatternMatchMode.CONTAINS ->
                conversationTitle.contains(pattern, ignoreCase = true) ||
                    standardTitle.contains(pattern, ignoreCase = true)

            PatternMatchMode.STARTS_WITH ->
                conversationTitle.startsWith(pattern, ignoreCase = true) ||
                    standardTitle.startsWith(pattern, ignoreCase = true)

            PatternMatchMode.REGEX -> try {
                val regex = Regex(pattern, RegexOption.IGNORE_CASE)
                regex.containsMatchIn(conversationTitle) || regex.containsMatchIn(standardTitle)
            } catch (_: Exception) {
                false
            }
        }
    }

    fun evaluate(
        allowlistMode: AllowlistMode,
        globalHideMessageText: Boolean,
        rules: List<SelectedConversation>,
        conversationTitle: String,
        standardTitle: String,
        rawMessage: String
    ): Decision {
        val matchedRule = rules.firstOrNull { rule ->
            matchesRule(rule, conversationTitle, standardTitle)
        }

        // Muted chats stay muted in BOTH ONLY_MY_CHATS and ALL_CHATS modes
        if (matchedRule != null && matchedRule.isMuted) {
            return Decision.Drop("Chat is muted")
        }

        val hideText = globalHideMessageText || (matchedRule?.hidePreview == true)
        val sanitizedMsg = if (hideText) "New message" else AsciiSanitizer.sanitizeMessage(rawMessage)

        return when (allowlistMode) {
            AllowlistMode.ONLY_MY_CHATS -> {
                if (matchedRule == null || !matchedRule.isEnabled) {
                    if (conversationTitle.isNotBlank()) {
                        Decision.RecordDiscovered(conversationTitle.take(60))
                    } else {
                        Decision.Drop("Empty title")
                    }
                } else {
                    val rawDisplayName = when {
                        !matchedRule.customNickname.isNullOrBlank() -> matchedRule.customNickname.trim()
                        conversationTitle.isNotBlank() -> conversationTitle
                        else -> standardTitle
                    }
                    Decision.Forward(
                        sender = AsciiSanitizer.sanitizeSender(rawDisplayName, matchedRule.customNickname),
                        message = sanitizedMsg,
                        matchedRuleId = matchedRule.id
                    )
                }
            }

            AllowlistMode.ALL_CHATS -> {
                // Forward every non-muted chat; preserve saved nicknames if any
                val rawDisplayName = when {
                    matchedRule != null && !matchedRule.customNickname.isNullOrBlank() ->
                        matchedRule.customNickname.trim()
                    conversationTitle.isNotBlank() -> conversationTitle
                    else -> standardTitle
                }
                Decision.Forward(
                    sender = AsciiSanitizer.sanitizeSender(rawDisplayName, matchedRule?.customNickname),
                    message = sanitizedMsg,
                    matchedRuleId = matchedRule?.id
                )
            }
        }
    }

    fun buildDedupKey(packageName: String, conversationTitle: String, rawMessage: String): String =
        "${packageName}_${conversationTitle}_${rawMessage.take(20)}"

    fun isDuplicateWithinWindow(
        key: String,
        lastKey: String,
        nowMs: Long,
        lastTimeMs: Long,
        windowMs: Long = 3000L
    ): Boolean = key == lastKey && (nowMs - lastTimeMs) < windowMs

    private val STATUS_BOILERPLATE = listOf(
        "checking for new messages",
        "whatsapp web is currently active",
        "tap for more info"
    )

    fun isStatusBoilerplate(rawMessage: String, conversationTitle: String = ""): Boolean {
        val msgLower = rawMessage.lowercase()
        val titleLower = conversationTitle.lowercase()
        return STATUS_BOILERPLATE.any { pattern ->
            msgLower.contains(pattern) || titleLower.contains(pattern)
        }
    }

    fun buildRepeatCooldownKey(packageName: String, sender: String, message: String): String =
        "${packageName}|${sender}|${message}"

    fun isWithinRepeatCooldown(
        key: String,
        nowMs: Long,
        recentMap: MutableMap<String, Long>,
        cooldownMs: Long = 65_000L
    ): Boolean {
        // Prune expired entries to keep RAM bounded
        val it = recentMap.entries.iterator()
        while (it.hasNext()) {
            if (nowMs - it.next().value >= cooldownMs) {
                it.remove()
            }
        }
        val lastSent = recentMap[key]
        return lastSent != null && (nowMs - lastSent) < cooldownMs
    }
}

/**
 * Play Store-compliant WhatsApp Notification Bridge for DeskBot OS.
 *
 * Compliance & Architecture Guarantees:
 * 1. Prominent Consent Gating: Zero processing occurs unless the user has explicitly accepted
 *    the in-app Notification Disclosure via [ConsentManager].
 * 2. Scope Minimization: Exclusively listens to official WhatsApp packages (personal & business).
 * 3. Progressive Allowlist Mode: Supports ONLY_MY_CHATS (default, strict allowlist + local discovery)
 *    and ALL_CHATS (preserves nicknames and keeps muted chats muted).
 * 4. Anti-Backlog Live Dispatcher: Bypasses offline queues, emits QoS 0, and rate-limits to protect
 *    the ESP8266 OLED buffer without historical backlog flood.
 */
class DeskBotNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var consentManager: ConsentManager
    private lateinit var database: DeskBotDatabase
    private var serviceStartTimeMs: Long = 0L

    // 3-second in-memory deduplication to suppress rapid-fire duplicate notifications
    private var lastNotifKey: String = ""
    private var lastNotifKeyTime: Long = 0L
    // 65-second in-memory cooldown for identical (packageName, sender, message) payloads
    private val recentForwardedPayloads = LinkedHashMap<String, Long>()
    private var heartbeatJob: Job? = null

    companion object {
        private const val TAG = "DeskBotNotifBridge"
        const val PKG_WHATSAPP = "com.whatsapp"
        const val PKG_WHATSAPP_BUSINESS = "com.whatsapp.w4b"
        val ALLOWED_PACKAGES = setOf(PKG_WHATSAPP, PKG_WHATSAPP_BUSINESS)
        const val MAX_NOTIFICATION_AGE_MS = 90_000L // 90 seconds max freshness
        const val REPEAT_COOLDOWN_MS = 65_000L // 65 seconds repeat suppression
        const val HEARTBEAT_INTERVAL_MS = 60_000L
    }

    override fun onCreate() {
        super.onCreate()
        serviceStartTimeMs = System.currentTimeMillis()
        consentManager = ConsentManager(applicationContext)
        database = DeskBotDatabase.getDatabase(applicationContext)
        Log.i(TAG, "DeskBotNotificationListener initialized at $serviceStartTimeMs")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                MqttManager.getInstance(applicationContext).publishListenerHeartbeat()
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    override fun onListenerDisconnected() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        super.onDestroy()
        heartbeatJob?.cancel()
        serviceScope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return

        val packageName = sbn.packageName ?: return
        if (packageName !in ALLOWED_PACKAGES) {
            return
        }

        // Anti-backlog gate: discard stale notifications older than 90s
        val now = System.currentTimeMillis()
        val postTime = sbn.postTime
        if (postTime > 0 && (now - postTime) > MAX_NOTIFICATION_AGE_MS) {
            Log.d(TAG, "Dropping stale WhatsApp notification (${(now - postTime) / 1000}s old)")
            return
        }

        // Anti-backlog gate: discard pre-existing notifications sitting in shade before listener started
        if (postTime > 0 && postTime < serviceStartTimeMs) {
            Log.d(TAG, "Dropping shade backlog notification posted prior to service launch")
            return
        }

        val notification = sbn.notification ?: return
        // Wall-clock event time captured at callback (postTime when available)
        val eventTimeMs = if (postTime > 0) postTime else now

        // Filter out ongoing or non-clearable background status notifications (calls, active session, message-check bars)
        if ((notification.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_NO_CLEAR)) != 0) {
            return
        }

        // Filter out Android group summary notifications (e.g. "3 new messages from 2 chats")
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0 ||
            NotificationCompat.isGroupSummary(notification)
        ) {
            return
        }

        serviceScope.launch {
            try {
                processWhatsAppNotification(packageName, notification, eventTimeMs)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing WhatsApp notification: ${e.message}", e)
            }
        }
    }

    private suspend fun processWhatsAppNotification(
        packageName: String,
        notification: Notification,
        eventTimeMs: Long
    ) {
        val prefs = consentManager.getBridgePreferencesNow()

        // 1. Play Store Policy Check: Explicit User Consent Verification
        if (!prefs.consentGranted) {
            Log.d(TAG, "Notification received but user consent is NOT granted. Dropping immediately.")
            return
        }

        // 2. Master switch & pause timer check
        if (!prefs.isBridgeActive()) {
            Log.d(TAG, "Bridge is OFF or paused. Dropping notification.")
            return
        }

        // 3. Per-app pill toggle check
        if (packageName == PKG_WHATSAPP && !prefs.allowWhatsAppPersonal) return
        if (packageName == PKG_WHATSAPP_BUSINESS && !prefs.allowWhatsAppBusiness) return

        val extras = notification.extras ?: return

        // 4. Extract conversation title and raw message text
        val groupTitle: String? = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
        val isGroup = !groupTitle.isNullOrBlank()
        val standardTitle: String = (extras.getCharSequence(Notification.EXTRA_TITLE)
            ?: extras.getString("android.title")
            ?: "").toString().trim()

        val conversationTitle: String = if (isGroup) groupTitle!! else standardTitle

        val rawMessage: String = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getString("android.text")
            ?: "").toString().trim()

        if (conversationTitle.isBlank() && rawMessage.isBlank()) {
            return
        }

        if (NotificationBridgePolicy.isStatusBoilerplate(rawMessage, conversationTitle)) {
            Log.d(TAG, "Dropping generic WhatsApp status boilerplate notification")
            return
        }

        // 3-second deduplication: same package + conversationTitle + first 20 chars of message
        val dedupKey = NotificationBridgePolicy.buildDedupKey(packageName, conversationTitle, rawMessage)
        val nowMs = System.currentTimeMillis()
        if (NotificationBridgePolicy.isDuplicateWithinWindow(dedupKey, lastNotifKey, nowMs, lastNotifKeyTime)) {
            Log.d(TAG, "3s dedup: dropping duplicate notification for '$conversationTitle'")
            return
        }
        lastNotifKey = dedupKey
        lastNotifKeyTime = nowMs

        // 5. Evaluate policy against Room rules for the active operator profile
        val filterDao = database.filterDao()
        val allRules = filterDao.getAllConversationsSyncForProfile(ALLOWED_PACKAGES.toList(), prefs.activeProfileId)
        val nowEpochMs = System.currentTimeMillis()

        when (
            val decision = NotificationBridgePolicy.evaluate(
                allowlistMode = prefs.allowlistMode,
                globalHideMessageText = prefs.globalHideMessageText,
                rules = allRules,
                conversationTitle = conversationTitle,
                standardTitle = standardTitle,
                rawMessage = rawMessage
            )
        ) {
            is NotificationBridgePolicy.Decision.Drop -> {
                Log.d(TAG, "Dropped WhatsApp notification ($conversationTitle): ${decision.reason}")
            }

            is NotificationBridgePolicy.Decision.RecordDiscovered -> {
                filterDao.recordDiscovered(
                    DiscoveredConversation(
                        conversationTitle = decision.conversationTitle,
                        appPackage = packageName,
                        lastSeenTimestamp = nowEpochMs,
                        isGroup = isGroup
                    )
                )
                Log.d(TAG, "Discovered non-allowlisted WhatsApp chat: '${decision.conversationTitle}'. Recorded locally.")
            }

            is NotificationBridgePolicy.Decision.Forward -> {
                val repeatKey = NotificationBridgePolicy.buildRepeatCooldownKey(
                    packageName = packageName,
                    sender = decision.sender,
                    message = decision.message
                )
                val forwardNowMs = System.currentTimeMillis()
                val suppressed = synchronized(recentForwardedPayloads) {
                    if (NotificationBridgePolicy.isWithinRepeatCooldown(
                            key = repeatKey,
                            nowMs = forwardNowMs,
                            recentMap = recentForwardedPayloads,
                            cooldownMs = REPEAT_COOLDOWN_MS
                        )
                    ) {
                        true
                    } else {
                        recentForwardedPayloads[repeatKey] = forwardNowMs
                        false
                    }
                }
                if (suppressed) {
                    Log.d(TAG, "65s repeat cooldown: suppressing re-posted notification for '${decision.sender}'")
                    return
                }

                val tsSeconds = eventTimeMs / 1000L
                Log.i(TAG, "Dispatching (${prefs.allowlistMode}): '${decision.sender}' | '${decision.message}'")
                val dispatched = MqttManager.getInstance(applicationContext).publishLiveNotification(
                    source = "WhatsApp",
                    sender = decision.sender,
                    msg = decision.message,
                    ts = tsSeconds,
                    eventTimeMs = eventTimeMs
                )
                if (dispatched) {
                    consentManager.incrementForwardedToday()
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {}
}
