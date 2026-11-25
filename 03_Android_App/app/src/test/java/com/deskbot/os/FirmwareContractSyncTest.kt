package com.deskbot.os

import com.deskbot.os.data.DeskTimetableEvent
import com.deskbot.os.data.TimetableSyncManager
import com.deskbot.os.util.AsciiSanitizer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit verification suite ensuring Android app payload schemas and sanitizers
 * strictly conform to the deployed ESP8266 DeskBot v4.5 firmware contract.
 */
class FirmwareContractSyncTest {

    @Test
    fun testAsciiSanitizer_stripsEmojisAndNonAscii() {
        val input = "Hey Alex! 👋 🚀 Check this out 😊"
        val sanitized = AsciiSanitizer.sanitizeMessage(input)
        assertEquals("Hey Alex! Check this out", sanitized)
        assertTrue(sanitized.all { it.code in 32..126 })
    }

    @Test
    fun testAsciiSanitizer_normalizesSmartQuotesAndDashes() {
        val input = "“Smart Quotes” & ‘Apostrophe’ — EmDash"
        val sanitized = AsciiSanitizer.sanitizeMessage(input)
        assertEquals("\"Smart Quotes\" & 'Apostrophe' - EmDash", sanitized)
    }

    @Test
    fun testAsciiSanitizer_normalizesAccentedLatin() {
        val input = "Renée & Jürgen"
        val sanitized = AsciiSanitizer.sanitizeSender(input)
        assertEquals("Renee & Jurgen", sanitized)
    }

    @Test
    fun testAsciiSanitizer_truncatesSenderTo15Chars() {
        val longSender = "Christopher Columbus University"
        val sanitized = AsciiSanitizer.sanitizeSender(longSender)
        assertEquals(15, sanitized.length)
        assertEquals("Christopher Col", sanitized)
    }

    @Test
    fun testAsciiSanitizer_usesCustomNicknameWhenProvided() {
        val sender = "+91 98765 43210"
        val nickname = "Mom ❤️"
        val sanitized = AsciiSanitizer.sanitizeSender(sender, customNickname = nickname)
        assertEquals("Mom", sanitized)
    }

    @Test
    fun testAsciiSanitizer_truncatesMessageTo38Chars() {
        val longMessage = "This is a super long WhatsApp notification message that exceeds the SH1106 buffer limit completely"
        val sanitized = AsciiSanitizer.sanitizeMessage(longMessage)
        assertTrue(sanitized.length <= 38)
        assertEquals("This is a super long WhatsApp notifica", sanitized)
    }

    @Test
    fun testAsciiSanitizer_fallbacksForEmptyOrBlank() {
        assertEquals("WhatsApp", AsciiSanitizer.sanitizeSender(""))
        assertEquals("New message", AsciiSanitizer.sanitizeMessage(""))
        assertEquals("Task", AsciiSanitizer.sanitizeTaskTitle(null))
        assertEquals("FOCUS", AsciiSanitizer.sanitizeTaskCategory("   "))
        assertEquals("Event", AsciiSanitizer.sanitizeTimetableTitle(""))
    }

    @Test
    fun testLiveNotificationPayload_matchesFirmwareContract() {
        val source = "WhatsApp"
        val rawSender = "Alexander The Great"
        val rawMsg = "Are you joining the product architecture sprint today?"
        val tsSeconds = 1795370100L

        val cleanSender = AsciiSanitizer.sanitizeSender(rawSender)
        val cleanMsg = AsciiSanitizer.sanitizeMessage(rawMsg)

        val json = JSONObject().apply {
            put("source", AsciiSanitizer.sanitize(source, 11, "WhatsApp"))
            put("sender", cleanSender)
            put("msg", cleanMsg)
            put("ts", tsSeconds)
        }

        assertEquals("WhatsApp", json.getString("source"))
        assertEquals("Alexander The G", json.getString("sender"))
        assertEquals(15, json.getString("sender").length)
        assertTrue(json.getString("msg").length <= 38)
        assertEquals(1795370100L, json.getLong("ts"))
    }

    @Test
    fun testTimetableSyncPayload_matchesFirmwareContract() {
        val events = listOf(
            DeskTimetableEvent(title = "Morning Standup 🔥", dayOfWeek = -1, hour = 9, minute = 30),
            DeskTimetableEvent(title = "Deep Work Block", dayOfWeek = 1, hour = 11, minute = 0),
            DeskTimetableEvent(title = "Disabled Event", dayOfWeek = 2, hour = 14, minute = 0, isEnabled = false)
        )

        val jsonStr = TimetableSyncManager.buildMqttPayload(events, clear = false)
        val json = JSONObject(jsonStr)

        assertFalse(json.getBoolean("clear"))
        val arr = json.getJSONArray("events")
        // Only enabled events included
        assertEquals(2, arr.length())

        val ev1 = arr.getJSONObject(0)
        assertEquals(-1, ev1.getInt("day"))
        assertEquals(9, ev1.getInt("hour"))
        assertEquals(30, ev1.getInt("minute"))
        assertEquals("Morning Standup", ev1.getString("title")) // Emoji stripped
        assertTrue(ev1.getString("title").length <= 21)

        val ev2 = arr.getJSONObject(1)
        assertEquals(1, ev2.getInt("day"))
        assertEquals(11, ev2.getInt("hour"))
        assertEquals(0, ev2.getInt("minute"))
        assertEquals("Deep Work Block", ev2.getString("title"))
    }

    @Test
    fun testTimetableSyncPayload_clearPayload() {
        val jsonStr = TimetableSyncManager.buildMqttPayload(emptyList(), clear = true)
        val json = JSONObject(jsonStr)

        assertTrue(json.getBoolean("clear"))
        assertEquals(0, json.getJSONArray("events").length())
    }

    @Test
    fun testTasksSyncPayload_matchesFirmwareContract() {
        val tasks = (1..8).map { i ->
            DeskTask(
                title = "Sprint Goal Task #$i with excessive description text",
                category = "SPRINT#$i",
                deadlineEpochMs = System.currentTimeMillis() + 3600_000L,
                isCompleted = i % 2 == 0
            )
        }

        val jsonStr = buildTasksMqttPayload(tasks)
        val json = JSONObject(jsonStr)
        val arr = json.getJSONArray("tasks")

        // Max tasks capped at 6 to match ESP8266 MAX_TASKS
        assertEquals(6, arr.length())

        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            assertTrue(obj.getString("title").length <= 23)
            assertTrue(obj.getString("category").length <= 7)
            assertTrue(obj.has("done"))
        }
    }
}
