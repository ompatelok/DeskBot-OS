package com.deskbot.os.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "deskbot_user_settings")

enum class ThemeMode {
    DARK,
    LIGHT
}

enum class OledScriptMode(val label: String) {
    AUTO_TRANSLITERATE("AUTO"),
    SENDER_TAG_ONLY("TAG"),
    STRICT_ASCII("ASCII");

    companion object {
        fun fromString(raw: String?): OledScriptMode =
            entries.firstOrNull { it.name == raw } ?: AUTO_TRANSLITERATE
    }
}

data class ReminderSettings(
    val eyeIntervalMin: Int = 20,
    val waterIntervalMin: Int = 40,
    val buzzerEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val preferredLanguage: String = "English",
    val oledScriptMode: OledScriptMode = OledScriptMode.AUTO_TRANSLITERATE
)

class SettingsManager(private val context: Context) {
    companion object {
        val KEY_EYE_INTERVAL = intPreferencesKey("eye_interval_min")
        val KEY_WATER_INTERVAL = intPreferencesKey("water_interval_min")
        val KEY_BUZZER_ENABLED = booleanPreferencesKey("buzzer_enabled")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_PREFERRED_LANGUAGE = stringPreferencesKey("preferred_language")
        val KEY_OLED_SCRIPT_MODE = stringPreferencesKey("oled_script_mode")

        val SUPPORTED_LANGUAGES = listOf(
            "English", "Hindi", "Gujarati", "Marathi", "Punjabi",
            "Bengali", "Tamil", "Telugu", "Kannada", "Malayalam", "Urdu"
        )
    }

    val reminderSettings: Flow<ReminderSettings> = context.settingsDataStore.data.map { prefs ->
        val theme = when (prefs[KEY_THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            else -> ThemeMode.DARK
        }
        ReminderSettings(
            eyeIntervalMin = prefs[KEY_EYE_INTERVAL] ?: 20,
            waterIntervalMin = prefs[KEY_WATER_INTERVAL] ?: 40,
            buzzerEnabled = prefs[KEY_BUZZER_ENABLED] ?: true,
            themeMode = theme,
            preferredLanguage = prefs[KEY_PREFERRED_LANGUAGE]?.takeIf { it.isNotBlank() } ?: "English",
            oledScriptMode = OledScriptMode.fromString(prefs[KEY_OLED_SCRIPT_MODE])
        )
    }

    suspend fun updateEyeInterval(minutes: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_EYE_INTERVAL] = minutes.coerceIn(10, 60)
        }
    }

    suspend fun updateWaterInterval(minutes: Int) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_WATER_INTERVAL] = minutes.coerceIn(15, 120)
        }
    }

    suspend fun setBuzzerEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_BUZZER_ENABLED] = enabled
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setPreferredLanguage(language: String) {
        val clean = language.trim().take(24).ifEmpty { "English" }
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_PREFERRED_LANGUAGE] = clean
        }
    }

    suspend fun setOledScriptMode(mode: OledScriptMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[KEY_OLED_SCRIPT_MODE] = mode.name
        }
    }
}
