package com.deskbot.os.data

import android.content.Context
import com.deskbot.os.util.AsciiSanitizer
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Scheduled Timetable Event synchronized with ESP8266 DeskBot v4.5 OLED display.
 *
 * Firmware Contract:
 * - Topic: deskbot/timetable/sync
 * - Max schedule count: 10 events (MAX_SCHED = 10)
 * - day: -1 for daily/everyday, or 0 (Sun) .. 6 (Sat)
 * - hour: 0..23
 * - minute: 0..59
 * - title: max 21 ASCII chars
 */
data class DeskTimetableEvent(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val dayOfWeek: Int = -1, // -1: Everyday, 0: Sun, 1: Mon, 2: Tue, 3: Wed, 4: Thu, 5: Fri, 6: Sat
    val hour: Int,
    val minute: Int,
    val isEnabled: Boolean = true
) {
    val dayLabel: String
        get() = when (dayOfWeek) {
            -1 -> "DAILY"
            0 -> "SUN"
            1 -> "MON"
            2 -> "TUE"
            3 -> "WED"
            4 -> "THU"
            5 -> "FRI"
            6 -> "SAT"
            else -> "DAILY"
        }

    val formattedTime: String
        get() {
            val h12 = when {
                hour == 0 -> 12
                hour > 12 -> hour - 12
                else -> hour
            }
            val amPm = if (hour >= 12) "PM" else "AM"
            return String.format("%02d:%02d %s", h12, minute, amPm)
        }
}

object TimetableSyncManager {

    private const val PREFS_NAME = "deskbot_timetable_prefs"
    private const val KEY_TIMETABLE_JSON = "timetable_events_json"

    fun loadPersistedTimetable(context: Context): List<DeskTimetableEvent> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_TIMETABLE_JSON, null) ?: return defaultTimetable()

        return try {
            val array = JSONArray(json)
            val list = mutableListOf<DeskTimetableEvent>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    DeskTimetableEvent(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.getString("title"),
                        dayOfWeek = obj.optInt("day", -1),
                        hour = obj.getInt("hour"),
                        minute = obj.getInt("minute"),
                        isEnabled = obj.optBoolean("enabled", true)
                    )
                )
            }
            if (list.isEmpty()) defaultTimetable() else list
        } catch (_: Exception) {
            defaultTimetable()
        }
    }

    fun savePersistedTimetable(context: Context, events: List<DeskTimetableEvent>) {
        try {
            val array = JSONArray()
            events.forEach { ev ->
                val obj = JSONObject().apply {
                    put("id", ev.id)
                    put("title", ev.title)
                    put("day", ev.dayOfWeek)
                    put("hour", ev.hour)
                    put("minute", ev.minute)
                    put("enabled", ev.isEnabled)
                }
                array.put(obj)
            }
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TIMETABLE_JSON, array.toString())
                .apply()
        } catch (_: Exception) {}
    }

    /**
     * Builds the exact JSON payload expected by ESP8266 DeskBot v4.5 `deskbot/timetable/sync`:
     * ```json
     * {
     *   "clear": false,
     *   "events": [
     *     {
     *       "day": -1,
     *       "hour": 9,
     *       "minute": 30,
     *       "title": "Standup"
     *     }
     *   ]
     * }
     * ```
     */
    fun buildMqttPayload(events: List<DeskTimetableEvent>, clear: Boolean = false): String {
        val root = JSONObject().apply {
            put("clear", clear)
            val array = JSONArray()
            if (!clear) {
                events.filter { it.isEnabled }.take(10).forEach { ev ->
                    val obj = JSONObject().apply {
                        put("day", ev.dayOfWeek)
                        put("hour", ev.hour.coerceIn(0, 23))
                        put("minute", ev.minute.coerceIn(0, 59))
                        put("title", com.deskbot.os.copyAsciiLabel(AsciiSanitizer.sanitizeTimetableTitle(ev.title), "Event"))
                    }
                    array.put(obj)
                }
            }
            put("events", array)
        }
        return root.toString()
    }

    private fun defaultTimetable(): List<DeskTimetableEvent> {
        return listOf(
            DeskTimetableEvent(title = "Morning Standup", dayOfWeek = -1, hour = 9, minute = 30),
            DeskTimetableEvent(title = "Deep Focus Block", dayOfWeek = -1, hour = 11, minute = 0),
            DeskTimetableEvent(title = "Hydrate & Posture", dayOfWeek = -1, hour = 14, minute = 30),
            DeskTimetableEvent(title = "Sprint Review", dayOfWeek = 5, hour = 16, minute = 0)
        )
    }
}
