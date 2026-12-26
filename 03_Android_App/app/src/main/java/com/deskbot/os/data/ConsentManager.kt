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
    val onboardingCompleted: Boolean = false,
    val activeProfileId: String = "default",
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietEndHour: Int = 7,
    val lastForwardedMs: Long = 0L
) {
    fun isEffectivelyPaused(nowMs: Long = System.currentTimeMillis()): Boolean {
        return pausedUntilMs > nowMs
    }

    /**
     * Half-open local quiet window [quietStartHour, quietEndHour).
     * For overnight wrap (e.g. 23 -> 7): 23:00 is IN, 07:00 is OUT.
     */
    fun isInQuietHours(hourOfDay: Int): Boolean {
        if (!quietHoursEnabled) return false
        val h = hourOfDay.coerceIn(0, 23)
        val start = quietStartHour.coerceIn(0, 23)
        val end = quietEndHour.coerceIn(0, 23)
        if (start == end) return false
        return if (start < end) {
            h in start until end
        } else {
            h >= start || h < end
        }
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
        val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val KEY_QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val KEY_QUIET_START_HOUR = intPreferencesKey("quiet_start_hour")
        val KEY_QUIET_END_HOUR = intPreferencesKey("quiet_end_hour")
        val KEY_LAST_FORWARDED_MS = longPreferencesKey("last_forwarded_ms")
    }

    private fun consentKeyFor(profileId: String) =
        if (profileId == "default") KEY_NOTIFICATION_CONSENT else booleanPreferencesKey("notif_consent_$profileId")

    private fun allowlistModeKeyFor(profileId: String) =
        if (profileId == "default") KEY_ALLOWLIST_MODE else stringPreferencesKey("allowlist_mode_$profileId")

    private fun allChatsConfirmedKeyFor(profileId: String) =
        if (profileId == "default") KEY_ALL_CHATS_CONFIRMED else booleanPreferencesKey("all_chats_confirmed_$profileId")

    private fun bridgeEnabledKeyFor(profileId: String) =
        if (profileId == "default") KEY_BRIDGE_ENABLED else booleanPreferencesKey("bridge_enabled_$profileId")

    private fun hideMsgKeyFor(profileId: String) =
        if (profileId == "default") KEY_GLOBAL_HIDE_MSG else booleanPreferencesKey("global_hide_msg_$profileId")

    private fun todayKey(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    val activeProfileIdFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
    }

    val isConsentGranted: Flow<Boolean> = context.dataStore.data.map { prefs ->
        val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
        prefs[consentKeyFor(pid)] ?: false
    }

    val allowlistMode: Flow<AllowlistMode> = context.dataStore.data.map { prefs ->
        val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
        AllowlistMode.fromString(prefs[allowlistModeKeyFor(pid)])
    }

    val bridgePreferences: Flow<BridgePreferences> = context.dataStore.data.map { prefs ->
        val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
        val today = todayKey()
        val storedDate = prefs[KEY_FORWARDED_TODAY_DATE]
        val count = if (storedDate == today) (prefs[KEY_FORWARDED_TODAY_COUNT] ?: 0) else 0
        val consent = prefs[consentKeyFor(pid)] ?: false
        BridgePreferences(
            consentGranted = consent,
            allowlistMode = AllowlistMode.fromString(prefs[allowlistModeKeyFor(pid)]),
            allChatsConfirmed = prefs[allChatsConfirmedKeyFor(pid)] ?: false,
            bridgeEnabled = prefs[bridgeEnabledKeyFor(pid)] ?: true,
            pausedUntilMs = prefs[KEY_PAUSED_UNTIL_MS] ?: 0L,
            globalHideMessageText = prefs[hideMsgKeyFor(pid)] ?: false,
            allowWhatsAppPersonal = prefs[KEY_ALLOW_WA_PERSONAL] ?: true,
            allowWhatsAppBusiness = prefs[KEY_ALLOW_WA_BUSINESS] ?: true,
            forwardedTodayCount = count,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: (prefs[KEY_NOTIFICATION_CONSENT] ?: false),
            activeProfileId = pid,
            quietHoursEnabled = prefs[KEY_QUIET_HOURS_ENABLED] ?: false,
            quietStartHour = prefs[KEY_QUIET_START_HOUR] ?: 23,
            quietEndHour = prefs[KEY_QUIET_END_HOUR] ?: 7,
            lastForwardedMs = prefs[KEY_LAST_FORWARDED_MS] ?: 0L
        )
    }

    suspend fun getActiveProfileIdNow(): String = activeProfileIdFlow.first()

    suspend fun setActiveProfileId(profileId: String) {
        context.dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_PROFILE_ID] = profileId
        }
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
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[consentKeyFor(pid)] = true
        }
    }

    suspend fun revokeConsent() {
        context.dataStore.edit { prefs ->
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[consentKeyFor(pid)] = false
        }
    }

    suspend fun setAllowlistMode(mode: AllowlistMode) {
        context.dataStore.edit { prefs ->
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[allowlistModeKeyFor(pid)] = mode.name
        }
    }

    suspend fun confirmAllChatsMode() {
        context.dataStore.edit { prefs ->
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[allChatsConfirmedKeyFor(pid)] = true
            prefs[allowlistModeKeyFor(pid)] = AllowlistMode.ALL_CHATS.name
        }
    }

    suspend fun setBridgeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[bridgeEnabledKeyFor(pid)] = enabled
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
            val pid = prefs[KEY_ACTIVE_PROFILE_ID] ?: "default"
            prefs[hideMsgKeyFor(pid)] = hide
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

    suspend fun setQuietHours(enabled: Boolean, startHour: Int = 23, endHour: Int = 7) {
        context.dataStore.edit { prefs ->
            prefs[KEY_QUIET_HOURS_ENABLED] = enabled
            prefs[KEY_QUIET_START_HOUR] = startHour.coerceIn(0, 23)
            prefs[KEY_QUIET_END_HOUR] = endHour.coerceIn(0, 23)
        }
    }

    suspend fun recordForwardedTimestamp(nowMs: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_FORWARDED_MS] = nowMs
        }
    }
}
