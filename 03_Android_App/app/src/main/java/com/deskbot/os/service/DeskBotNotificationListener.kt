package com.deskbot.os.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.deskbot.os.MqttManager
import com.deskbot.os.data.ConsentManager
import com.deskbot.os.data.DeskBotDatabase
import com.deskbot.os.data.DiscoveredConversation
import com.deskbot.os.data.SelectedConversation
import com.deskbot.os.util.AsciiSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Play Store-compliant WhatsApp Notification Bridge for DeskBot OS.
 *
 * Compliance & Architecture Guarantees:
 * 1. Prominent Consent Gating: Zero processing occurs unless the user has explicitly accepted
 *    the in-app Notification Disclosure via [ConsentManager].
 * 2. Scope Minimization: Exclusively listens to official WhatsApp packages (personal & business).
 * 3. Strict Allowlist Enforcement: Only explicit user-allowlisted chats are forwarded to MQTT.
 *    Non-allowlisted chats are never relayed; their sender titles are only discovered locally
 *    in the on-device Room database to enable 1-tap whitelisting.
 * 4. Custom Display Name (Nickname) Manager: Resolves user-configured 1-15 character ASCII aliases.
 * 5. Anti-Backlog Live Dispatcher: Bypasses offline queues, emits QoS 0, and rate-limits to protect
 *    the ESP8266 OLED buffer without historical backlog flood.
 */
class DeskBotNotificationListener : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var consentManager: ConsentManager
    private lateinit var database: DeskBotDatabase

    companion object {
        private const val TAG = "DeskBotNotifBridge"
        val ALLOWED_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")
    }

    override fun onCreate() {
        super.onCreate()
        consentManager = ConsentManager(applicationContext)
        database = DeskBotDatabase.getDatabase(applicationContext)
        Log.i(TAG, "DeskBotNotificationListener initialized")
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return

        val packageName = sbn.packageName ?: return
        if (packageName !in ALLOWED_PACKAGES) {
            return
        }

        val notification = sbn.notification ?: return

        // Filter out ongoing background tasks (calls, audio playback, file downloads)
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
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
                processWhatsAppNotification(sbn, packageName, notification)
            } catch (e: Exception) {
                Log.e(TAG, "Error processing WhatsApp notification: ${e.message}", e)
            }
        }
    }

    private suspend fun processWhatsAppNotification(
        sbn: StatusBarNotification,
        packageName: String,
        notification: Notification
    ) {
        // 1. Play Store Policy Check: Explicit User Consent Verification
        if (!consentManager.isConsentGrantedNow()) {
            Log.d(TAG, "Notification received but user consent is NOT granted. Dropping immediately.")
            return
        }

        val extras = notification.extras ?: return

        // 2. Extract conversation title and raw message text
        val groupTitle: String? = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
        val standardTitle: String = (extras.getCharSequence(Notification.EXTRA_TITLE)
            ?: extras.getString("android.title")
            ?: "").toString().trim()

        val conversationTitle: String = if (!groupTitle.isNullOrBlank()) groupTitle else standardTitle

        val rawMessage: String = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getString("android.text")
            ?: "").toString().trim()

        if (conversationTitle.isBlank() && rawMessage.isBlank()) {
            return
        }

        // 3. Match against User-Configured Allowlist from Room DB
        val filterDao = database.filterDao()
        val activeRules = filterDao.getActiveConversationsSync(ALLOWED_PACKAGES.toList())

        val matchedRule: SelectedConversation? = activeRules.firstOrNull { rule ->
            matchesRule(rule, conversationTitle, standardTitle)
        }

        val nowEpochMs = System.currentTimeMillis()

        if (matchedRule == null) {
            // Not allowlisted: strictly drop content to protect privacy.
            // Record discovered conversation title for convenient in-app 1-tap addition.
            if (conversationTitle.isNotBlank()) {
                filterDao.recordDiscovered(
                    DiscoveredConversation(
                        conversationTitle = conversationTitle.take(60),
                        appPackage = packageName,
                        lastSeenTimestamp = nowEpochMs
                    )
                )
                Log.d(TAG, "Discovered non-allowlisted WhatsApp chat: '$conversationTitle'. Recorded locally, not forwarded.")
            }
            return
        }

        // 4. Resolve Custom Display Name (Nickname)
        // If a nickname is set, use it; otherwise fall back to conversation or sender title
        val rawDisplayName: String = when {
            !matchedRule.customNickname.isNullOrBlank() -> matchedRule.customNickname.trim()
            conversationTitle.isNotBlank() -> conversationTitle
            else -> standardTitle
        }

        // 5. Strict ASCII Sanitization conforming to ESP8266 SH1106 OLED contract
        val sanitizedSender = AsciiSanitizer.sanitizeSender(
            sender = rawDisplayName,
            customNickname = matchedRule.customNickname
        )
        val sanitizedMsg = AsciiSanitizer.sanitizeMessage(rawMessage)
        val tsSeconds = nowEpochMs / 1000L

        Log.i(TAG, "Allowlisted alert: '$conversationTitle' -> Custom Display: '$sanitizedSender' | Msg: '$sanitizedMsg'")

        // 6. Live Anti-Backlog Dispatcher (QoS 0, retain = false, zero backlog queueing)
        MqttManager.getInstance(applicationContext).publishLiveNotification(
            source = "WhatsApp",
            sender = sanitizedSender,
            msg = sanitizedMsg,
            ts = tsSeconds
        )
    }

    private fun matchesRule(
        rule: SelectedConversation,
        conversationTitle: String,
        standardTitle: String
    ): Boolean {
        if (!rule.isEnabled) return false
        val rulePattern = rule.conversationTitle.trim()

        return if (rule.matchType.equals("regex", ignoreCase = true)) {
            try {
                val regex = Regex(rulePattern, RegexOption.IGNORE_CASE)
                regex.containsMatchIn(conversationTitle) || regex.containsMatchIn(standardTitle)
            } catch (_: Exception) {
                false
            }
        } else {
            rulePattern.equals(conversationTitle, ignoreCase = true) ||
            rulePattern.equals(standardTitle, ignoreCase = true)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {}
}
