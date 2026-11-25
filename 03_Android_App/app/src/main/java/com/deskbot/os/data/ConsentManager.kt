package com.deskbot.os.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Context.dataStore by preferencesDataStore(name = "deskbot_consent_prefs")

enum class AllowlistMode {
    ONLY_MY_CHATS,
    ALL_CHATS;

    companion object {
        fun fromString(value: String?): AllowlistMode {
            return entries.firstOrNull { it.name == value } ?: ONLY_MY_CHATS
        }
    }
}

enum class PatternMatchMode(val dbValue: String, val label: String) {
    EXACT("exact", "Exact"),
    CONTAINS("contains", "Contains"),
    STARTS_WITH("starts_with", "Starts with"),
    REGEX("regex", "Regex");

    companion object {
        fun fromDb(value: String?): PatternMatchMode {
            return entries.firstOrNull { it.dbValue.equals(value, ignoreCase = true) } ?: EXACT
        }
    }
}

data class BridgePreferences(
    val consentGranted: Boolean = false,
    val allowlistMode: AllowlistMode = AllowlistMode.ONLY_MY_CHATS,
    val allChatsConfirmed: Boolean = false,
    val bridgeEnabled: Boolean = true,
    val pausedUntilMs: Long = 0L,
    val globalHideMessageText: Boolean = false,
    val allowWhatsAppPersonal: Boolean = true,
    val allowWhatsAppBusiness: Boolean = true,
    val forwardedTodayCount: Int = 0,
    val onboardingCompleted: Boolean = false
) {
    fun isEffectivelyPaused(nowMs: Long = System.currentTimeMillis()): Boolean {
        return pausedUntilMs > nowMs
    }

    fun isBridgeActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        return bridgeEnabled && !isEffectivelyPaused(nowMs)
    }
}

class ConsentManager(private val context: Context) {
    companion object {
        val KEY_NOTIFICATION_CONSENT = booleanPreferencesKey("notif_disclosure_acknowledged")
        val KEY_ALLOWLIST_MODE = stringPreferencesKey("allowlist_mode")
        val KEY_ALL_CHATS_CONFIRMED = booleanPreferencesKey("all_chats_confirmed")
        val KEY_BRIDGE_ENABLED = booleanPreferencesKey("bridge_enabled")
        val KEY_PAUSED_UNTIL_MS = longPreferencesKey("bridge_paused_until_ms")
        val KEY_GLOBAL_HIDE_MSG = booleanPreferencesKey("global_hide_msg_text")
        val KEY_ALLOW_WA_PERSONAL = booleanPreferencesKey("allow_wa_personal")
        val KEY_ALLOW_WA_BUSINESS = booleanPreferencesKey("allow_wa_business")
        val KEY_FORWARDED_TODAY_COUNT = intPreferencesKey("forwarded_today_count")
        val KEY_FORWARDED_TODAY_DATE = stringPreferencesKey("forwarded_today_date")
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    private fun todayKey(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    val isConsentGranted: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[KEY_NOTIFICATION_CONSENT] ?: false
    }

    val allowlistMode: Flow<AllowlistMode> = context.dataStore.data.map { prefs ->
        AllowlistMode.fromString(prefs[KEY_ALLOWLIST_MODE])
    }

    val bridgePreferences: Flow<BridgePreferences> = context.dataStore.data.map { prefs ->
        val today = todayKey()
        val storedDate = prefs[KEY_FORWARDED_TODAY_DATE]
        val count = if (storedDate == today) (prefs[KEY_FORWARDED_TODAY_COUNT] ?: 0) else 0
        val consent = prefs[KEY_NOTIFICATION_CONSENT] ?: false
        BridgePreferences(
            consentGranted = consent,
            allowlistMode = AllowlistMode.fromString(prefs[KEY_ALLOWLIST_MODE]),
            allChatsConfirmed = prefs[KEY_ALL_CHATS_CONFIRMED] ?: false,
            bridgeEnabled = prefs[KEY_BRIDGE_ENABLED] ?: true,
            pausedUntilMs = prefs[KEY_PAUSED_UNTIL_MS] ?: 0L,
            globalHideMessageText = prefs[KEY_GLOBAL_HIDE_MSG] ?: false,
            allowWhatsAppPersonal = prefs[KEY_ALLOW_WA_PERSONAL] ?: true,
            allowWhatsAppBusiness = prefs[KEY_ALLOW_WA_BUSINESS] ?: true,
            forwardedTodayCount = count,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: consent
        )
    }

    suspend fun getBridgePreferencesNow(): BridgePreferences = bridgePreferences.first()

    suspend fun isConsentGrantedNow(): Boolean {
        return context.dataStore.data.map { it[KEY_NOTIFICATION_CONSENT] ?: false }.first()
    }

    suspend fun getAllowlistModeNow(): AllowlistMode {
        return allowlistMode.first()
    }

    suspend fun recordConsentGranted() {
        context.dataStore.edit { prefs ->
            prefs[KEY_NOTIFICATION_CONSENT] = true
        }
    }

    suspend fun revokeConsent() {
        context.dataStore.edit { prefs ->
            prefs[KEY_NOTIFICATION_CONSENT] = false
        }
    }

    suspend fun setAllowlistMode(mode: AllowlistMode) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ALLOWLIST_MODE] = mode.name
        }
    }

    suspend fun confirmAllChatsMode() {
        context.dataStore.edit { prefs ->
            prefs[KEY_ALL_CHATS_CONFIRMED] = true
            prefs[KEY_ALLOWLIST_MODE] = AllowlistMode.ALL_CHATS.name
        }
    }

    suspend fun setBridgeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BRIDGE_ENABLED] = enabled
            if (enabled) prefs[KEY_PAUSED_UNTIL_MS] = 0L
        }
    }

    suspend fun pauseBridgeUntil(untilMs: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_PAUSED_UNTIL_MS] = untilMs
        }
    }

    suspend fun setGlobalHideMessageText(hide: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_GLOBAL_HIDE_MSG] = hide
        }
    }

    suspend fun setAllowWhatsAppPersonal(allow: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ALLOW_WA_PERSONAL] = allow
        }
    }

    suspend fun setAllowWhatsAppBusiness(allow: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ALLOW_WA_BUSINESS] = allow
        }
    }

    suspend fun incrementForwardedToday() {
        val today = todayKey()
        context.dataStore.edit { prefs ->
            val storedDate = prefs[KEY_FORWARDED_TODAY_DATE]
            val current = if (storedDate == today) (prefs[KEY_FORWARDED_TODAY_COUNT] ?: 0) else 0
            prefs[KEY_FORWARDED_TODAY_DATE] = today
            prefs[KEY_FORWARDED_TODAY_COUNT] = current + 1
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_COMPLETED] = completed
        }
    }
}
