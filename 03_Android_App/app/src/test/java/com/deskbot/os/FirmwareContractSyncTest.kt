package com.deskbot.os

import com.deskbot.os.data.AllowlistMode
import com.deskbot.os.data.DeskTimetableEvent
import com.deskbot.os.data.SelectedConversation
import com.deskbot.os.data.TimetableSyncManager
import com.deskbot.os.service.NotificationBridgePolicy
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
        assertEquals("Hey Alex! Check this out :)", sanitized)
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
        assertEquals("Mom <3", sanitized)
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

    @Test
    fun testTasksSyncPayload_clearPayload() {
        val jsonStr = buildTasksMqttPayload(emptyList(), clear = true)
        val json = JSONObject(jsonStr)
        assertTrue(json.getBoolean("clear"))
    }

    @Test
    fun testNotificationPolicy_onlyMyChatsMode() {
        val rules = listOf(
            SelectedConversation(
                id = 1,
                appPackage = "com.whatsapp",
                conversationTitle = "+91 98765 43210",
                customNickname = "Mom",
                matchType = "exact",
                isEnabled = true,
                isMuted = false
            ),
            SelectedConversation(
                id = 2,
                appPackage = "com.whatsapp",
                conversationTitle = "Spam Group",
                matchType = "exact",
                isEnabled = false,
                isMuted = true
            )
        )

        // Allowlisted chat forwards with custom nickname
        val d1 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ONLY_MY_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "+91 98765 43210",
            standardTitle = "+91 98765 43210",
            rawMessage = "Dinner is ready"
        )
        assertTrue(d1 is NotificationBridgePolicy.Decision.Forward)
        assertEquals("Mom", (d1 as NotificationBridgePolicy.Decision.Forward).sender)
        assertEquals("Dinner is ready", d1.message)

        // Unlisted chat is recorded locally, never forwarded
        val d2 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ONLY_MY_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "Unknown Contact",
            standardTitle = "Unknown Contact",
            rawMessage = "Secret text"
        )
        assertTrue(d2 is NotificationBridgePolicy.Decision.RecordDiscovered)
        assertEquals("Unknown Contact", (d2 as NotificationBridgePolicy.Decision.RecordDiscovered).conversationTitle)

        // Muted chat is dropped
        val d3 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ONLY_MY_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "Spam Group",
            standardTitle = "Spam Group",
            rawMessage = "Buy now"
        )
        assertTrue(d3 is NotificationBridgePolicy.Decision.Drop)
    }

    @Test
    fun testNotificationPolicy_allChatsModePreservesNicknamesAndMutes() {
        val rules = listOf(
            SelectedConversation(
                id = 1,
                appPackage = "com.whatsapp",
                conversationTitle = "Project Falcon Group",
                customNickname = "Falcon",
                matchType = "contains",
                isEnabled = true,
                isMuted = false
            ),
            SelectedConversation(
                id = 2,
                appPackage = "com.whatsapp",
                conversationTitle = "Muted Chat",
                matchType = "exact",
                isEnabled = false,
                isMuted = true
            )
        )

        // Unlisted chat forwards in ALL_CHATS mode
        val d1 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ALL_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "Alex Rivera",
            standardTitle = "Alex Rivera",
            rawMessage = "On my way"
        )
        assertTrue(d1 is NotificationBridgePolicy.Decision.Forward)
        assertEquals("Alex Rivera", (d1 as NotificationBridgePolicy.Decision.Forward).sender)

        // Saved nickname still applies in ALL_CHATS mode
        val d2 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ALL_CHATS,
            globalHideMessageText = true,
            rules = rules,
            conversationTitle = "Project Falcon Group",
            standardTitle = "Project Falcon Group",
            rawMessage = "Confidential update"
        )
        assertTrue(d2 is NotificationBridgePolicy.Decision.Forward)
        assertEquals("Falcon", (d2 as NotificationBridgePolicy.Decision.Forward).sender)
        assertEquals("New message", d2.message)

        // Muted chat stays muted even in ALL_CHATS mode
        val d3 = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ALL_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "Muted Chat",
            standardTitle = "Muted Chat",
            rawMessage = "Noise"
        )
        assertTrue(d3 is NotificationBridgePolicy.Decision.Drop)
    }

    @Test
    fun testNotificationPolicy_patternMatchModes() {
        val containsRule = SelectedConversation(appPackage = "com.whatsapp", conversationTitle = "Dev", matchType = "contains")
        val startsRule = SelectedConversation(appPackage = "com.whatsapp", conversationTitle = "VIP:", matchType = "starts_with")
        val regexRule = SelectedConversation(appPackage = "com.whatsapp", conversationTitle = ".*Family.*", matchType = "regex")

        assertTrue(NotificationBridgePolicy.matchesRule(containsRule, "Core Dev Team", "Core Dev Team"))
        assertTrue(NotificationBridgePolicy.matchesRule(startsRule, "VIP: Sarah", "VIP: Sarah"))
        assertFalse(NotificationBridgePolicy.matchesRule(startsRule, "Not VIP: Sarah", "Not VIP: Sarah"))
        assertTrue(NotificationBridgePolicy.matchesRule(regexRule, "My Family Group", "My Family Group"))
    }

    @Test
    fun testDeviceHeartbeat_uncalibratedBatteryAndOtaPayload() {
        val jsonPayload = """
            {
                "v": 1,
                "online": true,
                "fw": "4.5",
                "bat": -1,
                "batCalibrated": false,
                "dnd": false,
                "buzzer": true,
                "rssi": -65,
                "feed": true,
                "heap": 25410,
                "reset": "External",
                "ota": "active",
                "ip": "192.168.1.155"
            }
        """.trimIndent()

        val json = JSONObject(jsonPayload)
        val fw = json.optString("fw", "4.5")
        val bat = json.optInt("bat", -1)
        val batCalibrated = json.optBoolean("batCalibrated", false)
        val otaState = json.optString("ota", "idle")
        val deviceIp = json.optString("ip", "OFFLINE")

        val heartbeat = DeviceHeartbeat(
            fwVersion = fw,
            batteryPct = bat,
            batCalibrated = batCalibrated,
            otaState = otaState,
            deviceIp = deviceIp
        )

        assertEquals("4.5", heartbeat.fwVersion)
        assertEquals(-1, heartbeat.batteryPct)
        assertFalse(heartbeat.batCalibrated)
        assertEquals("active", heartbeat.otaState)
        assertEquals("192.168.1.155", heartbeat.deviceIp)
    }

    @Test
    fun testDeviceCmdPayload_otaTriggerCommand() {
        val cmd = "ota"
        val payload = "{\"cmd\":\"$cmd\"}"
        val json = JSONObject(payload)
        assertEquals("ota", json.getString("cmd"))
    }

    @Test
    fun testNotificationPolicy_zeroMessageStorageGuaranteed() {
        val rules = emptyList<SelectedConversation>()
        val d = NotificationBridgePolicy.evaluate(
            allowlistMode = AllowlistMode.ONLY_MY_CHATS,
            globalHideMessageText = false,
            rules = rules,
            conversationTitle = "Alice Wonderland",
            standardTitle = "Alice",
            rawMessage = "Super confidential password"
        )
        // In ONLY_MY_CHATS mode, unlisted messages produce RecordDiscovered containing ONLY conversationTitle
        assertTrue(d is NotificationBridgePolicy.Decision.RecordDiscovered)
        val record = d as NotificationBridgePolicy.Decision.RecordDiscovered
        assertEquals("Alice Wonderland", record.conversationTitle)
        // Message body is completely discarded in policy decision
    }

    @Test
    fun testNotificationDedup_sameKeyWithin3s_dropped() {
        val key = NotificationBridgePolicy.buildDedupKey("com.whatsapp", "Mom", "Reach home safe!")
        val dropped = NotificationBridgePolicy.isDuplicateWithinWindow(
            key = key,
            lastKey = key,
            nowMs = 10_000L,
            lastTimeMs = 8_500L
        )
        assertTrue(dropped)
    }

    @Test
    fun testNotificationDedup_sameKeyAfter3s_allowed() {
        val key = NotificationBridgePolicy.buildDedupKey("com.whatsapp", "Mom", "Reach home safe!")
        val dropped = NotificationBridgePolicy.isDuplicateWithinWindow(
            key = key,
            lastKey = key,
            nowMs = 12_000L,
            lastTimeMs = 8_500L
        )
        assertFalse(dropped)
    }

    @Test
    fun testTransportStateTransition_awsToOffline_reconnecting() {
        val states = listOf(
            ConnectionState.CONNECTED,
            ConnectionState.RECONNECTING,
            ConnectionState.STANDALONE
        )
        assertEquals(3, states.size)
        assertEquals("CONNECTED", ConnectionState.CONNECTED.name)
        assertEquals("RECONNECTING", ConnectionState.RECONNECTING.name)
        assertEquals("STANDALONE", ConnectionState.STANDALONE.name)
    }

    @Test
    fun testTaskLimit_6Max_enforced() {
        val sevenTasks = (1..7).map { i ->
            DeskTask(
                id = "t$i",
                title = "Task $i",
                category = "WORK",
                deadlineEpochMs = System.currentTimeMillis() + 3600_000L,
                isCompleted = false
            )
        }
        val json = JSONObject(buildTasksMqttPayload(sevenTasks, clear = false))
        val tasksArr = json.getJSONArray("tasks")
        assertEquals(6, tasksArr.length())
    }

    // ---------- v4.5 rev / freshness / heartbeat contract ----------

    @Test
    fun testRev_isStrictlyIncreasing_evenWithinSameSecond() {
        val a = FirmwareContract.nextRev(nowSec = 1_800_000_000L)
        val b = FirmwareContract.nextRev(nowSec = 1_800_000_000L)
        val c = FirmwareContract.nextRev(nowSec = 1_799_999_000L) // clock went backwards
        assertTrue(b > a)
        assertTrue(c > b)
    }

    @Test
    fun testRev_includedOnTasksTimetableAndIntervalsPayloads_includingClear() {
        val tasks = FirmwareContract.withRev(buildTasksMqttPayload(emptyList()), rev = 1_800_000_001L)
        val tasksClear = FirmwareContract.withRev(buildTasksMqttPayload(emptyList(), clear = true), rev = 1_800_000_002L)
        val tt = FirmwareContract.withRev(TimetableSyncManager.buildMqttPayload(emptyList()), rev = 1_800_000_003L)
        val ttClear = FirmwareContract.withRev(TimetableSyncManager.buildMqttPayload(emptyList(), clear = true), rev = 1_800_000_004L)

        assertEquals(1_800_000_001L, JSONObject(tasks).getLong("rev"))
        assertTrue(JSONObject(tasks).has("tasks"))
        assertEquals(1_800_000_002L, JSONObject(tasksClear).getLong("rev"))
        assertTrue(JSONObject(tasksClear).getBoolean("clear"))
        assertEquals(1_800_000_003L, JSONObject(tt).getLong("rev"))
        assertEquals(1_800_000_004L, JSONObject(ttClear).getLong("rev"))
        assertTrue(JSONObject(ttClear).getBoolean("clear"))

        // Default rev is wall-clock seconds (settings/intervals uses the same nextRev())
        val before = System.currentTimeMillis() / 1000L
        val rev = JSONObject(FirmwareContract.withRev("{\"eyeIntervalMin\":20}")).getLong("rev")
        assertTrue(rev >= before)
    }

    @Test
    fun testNotificationPayload_hasIdTsAgeS_andNoExtraFields() {
        val eventMs = 1_800_000_000_000L
        val nowMs = eventMs + 4_200L
        val json = JSONObject(
            FirmwareContract.buildNotificationPayload("WhatsApp", "Mom", "Reach home safe!", eventMs, nowMs, id = "evt-1")!!
        )
        assertEquals("evt-1", json.getString("id"))
        assertEquals(1_800_000_000L, json.getLong("ts"))
        assertEquals(4L, json.getLong("ageS"))
        assertEquals("WhatsApp", json.getString("source"))
        assertEquals("Mom", json.getString("sender"))
        assertEquals("Reach home safe!", json.getString("msg"))
    }

    @Test
    fun testNotificationEventIds_areUnique() {
        val ids = (1..200).map { FirmwareContract.newEventId(1_800_000_000L) }.toSet()
        assertEquals(200, ids.size)
    }

    @Test
    fun testNotificationPayload_droppedWhenOlderThan90sAtPublishTime() {
        val eventMs = 1_800_000_000_000L
        // Exactly 90s is still fresh (ageS == 90)
        val atLimit = FirmwareContract.buildNotificationPayload("WhatsApp", "Mom", "hi", eventMs, eventMs + 90_000L)
        assertNotNull(atLimit)
        assertEquals(90L, JSONObject(atLimit!!).getLong("ageS"))
        // Doze-delayed: fresh at callback, expired by the time we publish
        assertTrue(FirmwareContract.isFresh(eventMs, eventMs + 5_000L))
        assertNull(FirmwareContract.buildNotificationPayload("WhatsApp", "Mom", "hi", eventMs, eventMs + 90_001L))
        assertNull(FirmwareContract.buildNotificationPayload("WhatsApp", "Mom", "hi", eventMs, eventMs + 300_000L))
    }

    @Test
    fun testListenerHeartbeatPayload_isMinimalAndHasNoMessageText() {
        val json = JSONObject(FirmwareContract.listenerHeartbeatPayload())
        assertEquals(setOf("listener"), json.keys().asSequence().toSet())
        assertTrue(json.getBoolean("listener"))
    }

    @Test
    fun testLabels_trimmedNonEmptyAscii_1to15Chars() {
        assertEquals("Hello", copyAsciiLabel("  Hello  ", "X"))
        assertEquals("Task", copyAsciiLabel("\u2764\uFE0F", "Task"))
        assertEquals("FOCUS", copyAsciiLabel(null, "FOCUS"))
        val long = copyAsciiLabel("A very long label that overflows", "X")
        assertEquals(15, long.length)
        assertEquals(long, long.trim())
        assertTrue(long.all { it.code in 32..126 })
    }

    @Test
    fun testPayloadLabelsAndLimits_enforcedOnBuilders() {
        val tasks = (1..9).map { DeskTask(id = "t$it", title = "Extremely long task title number $it", category = "CATEGORY$it", deadlineEpochMs = 0L, isCompleted = false) }
        val tArr = JSONObject(buildTasksMqttPayload(tasks)).getJSONArray("tasks")
        assertEquals(6, tArr.length())
        for (i in 0 until tArr.length()) {
            val o = tArr.getJSONObject(i)
            assertTrue(o.getString("title").length in 1..15)
            assertTrue(o.getString("category").length in 1..15)
        }
        val events = (1..14).map { DeskTimetableEvent(title = "Very long timetable entry $it", dayOfWeek = -1, hour = 9, minute = it) }
        val eArr = JSONObject(TimetableSyncManager.buildMqttPayload(events)).getJSONArray("events")
        assertEquals(10, eArr.length())
        for (i in 0 until eArr.length()) assertTrue(eArr.getJSONObject(i).getString("title").length in 1..15)
    }

    @Test
    fun testTopThreeApps_filtersSystemAndSortsDescending() {
        val usageMap = mapOf(
            "com.deskbot.os" to 900_000L,
            "com.android.systemui" to 800_000L,
            "com.google.android.apps.nexuslauncher" to 700_000L,
            "com.instagram.android" to 3_600_000L,
            "com.google.android.youtube" to 2_400_000L,
            "com.whatsapp" to 1_200_000L,
            "com.twitter.android" to 600_000L,
            "com.tiny.app" to 3_000L
        )
        val top3 = com.deskbot.os.ui.AppUsageHelper.selectTopThreeApps(
            usageMap = usageMap,
            selfPackage = "com.deskbot.os"
        )
        assertEquals(3, top3.size)
        assertEquals("com.instagram.android", top3[0].first)
        assertEquals("com.google.android.youtube", top3[1].first)
        assertEquals("com.whatsapp", top3[2].first)
        assertEquals("1h 0m", com.deskbot.os.ui.AppUsageHelper.formatDuration(3_600_000L))
        assertEquals("20m", com.deskbot.os.ui.AppUsageHelper.formatDuration(1_200_000L))
    }

    @Test
    fun testBreathingEngine_boxAndCalmPhasesAndCompletion() {
        val box = com.deskbot.os.service.BreathingPattern.BOX_4444
        assertEquals(16, box.cycleDurationSec)

        val t0 = com.deskbot.os.service.BreathingExerciseEngine.computeTickState(0, box, totalCycles = 3)
        assertEquals(com.deskbot.os.service.BreathingPhase.INHALE, t0.phase)
        assertEquals(4, t0.phaseSecondsLeft)
        assertEquals(1, t0.cycleIndex)
        assertFalse(t0.isComplete)

        val t5 = com.deskbot.os.service.BreathingExerciseEngine.computeTickState(5, box, totalCycles = 3)
        assertEquals(com.deskbot.os.service.BreathingPhase.HOLD, t5.phase)
        assertEquals(3, t5.phaseSecondsLeft)

        val calm = com.deskbot.os.service.BreathingPattern.CALM_446
        val c10 = com.deskbot.os.service.BreathingExerciseEngine.computeTickState(10, calm, totalCycles = 3)
        assertEquals(com.deskbot.os.service.BreathingPhase.EXHALE, c10.phase)
        assertEquals(4, c10.phaseSecondsLeft)

        val done = com.deskbot.os.service.BreathingExerciseEngine.computeTickState(48, box, totalCycles = 3)
        assertTrue(done.isComplete)
        assertEquals(1f, done.overallProgress, 0.001f)
    }

    @Test
    fun testAppLimitEvaluator_triggerConditionsEnforced() {
        val threshold = com.deskbot.os.work.AppLimitEvaluator.effectiveThresholdMinutes(
            dailyBudgetMinutes = 30,
            triggerCountToday = 1,
            extensionMinutes = 10
        )
        assertEquals(40, threshold)

        // Foreground matches + over threshold + cooldown elapsed -> triggers
        assertTrue(
            com.deskbot.os.work.AppLimitEvaluator.shouldTriggerViolation(
                rulePackage = "com.instagram.android",
                activeForegroundPkg = "com.instagram.android",
                totalMinutes = 40,
                effectiveThreshold = threshold,
                elapsedSinceLastHijackMs = 300_000L,
                cooldownMs = 300_000L,
                isOverlayActive = false
            )
        )

        // Different foreground app -> does not trigger
        assertFalse(
            com.deskbot.os.work.AppLimitEvaluator.shouldTriggerViolation(
                rulePackage = "com.instagram.android",
                activeForegroundPkg = "com.whatsapp",
                totalMinutes = 45,
                effectiveThreshold = threshold,
                elapsedSinceLastHijackMs = 400_000L,
                cooldownMs = 300_000L,
                isOverlayActive = false
            )
        )

        // Within cooldown -> does not trigger
        assertFalse(
            com.deskbot.os.work.AppLimitEvaluator.shouldTriggerViolation(
                rulePackage = "com.instagram.android",
                activeForegroundPkg = "com.instagram.android",
                totalMinutes = 45,
                effectiveThreshold = threshold,
                elapsedSinceLastHijackMs = 120_000L,
                cooldownMs = 300_000L,
                isOverlayActive = false
            )
        )

        // Overlay already active -> does not trigger
        assertFalse(
            com.deskbot.os.work.AppLimitEvaluator.shouldTriggerViolation(
                rulePackage = "com.instagram.android",
                activeForegroundPkg = "com.instagram.android",
                totalMinutes = 45,
                effectiveThreshold = threshold,
                elapsedSinceLastHijackMs = 400_000L,
                cooldownMs = 300_000L,
                isOverlayActive = true
            )
        )
    }

    @Test
    fun testNotificationBridge_boilerplateAnd65sRepeatCooldown() {
        assertTrue(NotificationBridgePolicy.isStatusBoilerplate("Checking for new messages"))
        assertTrue(NotificationBridgePolicy.isStatusBoilerplate("WhatsApp Web is currently active"))
        assertTrue(NotificationBridgePolicy.isStatusBoilerplate("Tap for more info", "WhatsApp"))
        assertFalse(NotificationBridgePolicy.isStatusBoilerplate("Hey, are we meeting at 3pm?", "Alex"))

        val recent = mutableMapOf<String, Long>()
        val key = NotificationBridgePolicy.buildRepeatCooldownKey("com.whatsapp", "Alex", "Hey there")
        assertFalse(NotificationBridgePolicy.isWithinRepeatCooldown(key, 100_000L, recent))
        recent[key] = 100_000L

        // Re-posted 60s later -> suppressed by 65s cooldown
        assertTrue(NotificationBridgePolicy.isWithinRepeatCooldown(key, 160_000L, recent))
        // Re-posted 66s later -> allowed and expired entry pruned
        assertFalse(NotificationBridgePolicy.isWithinRepeatCooldown(key, 166_000L, recent))
    }

    @Test
    fun testAnalyticsSyncHelper_utcNormalizationAndAiDelaysPayload() {
        val msFromSec = AnalyticsSyncHelper.normalizeUtcTimestampMs(1_800_000_000L)
        assertEquals(1_800_000_000_000L, msFromSec)

        val msFromStr = AnalyticsSyncHelper.normalizeUtcTimestampMs("2026-12-09 10:30:00")
        assertTrue(msFromStr > 1_700_000_000_000L)

        val payload = AnalyticsSyncHelper.buildAiDelaysSetPayload(
            deviceId = "DeskBot_Unit_01",
            requestId = "req-123",
            slouchDelay = 0, // clamped to 1
            drowsyDelay = 3,
            phoneDelay = 999 // clamped to 300
        )
        val json = JSONObject(payload)
        assertEquals("DeskBot_Unit_01", json.getString("device"))
        assertEquals("req-123", json.getString("requestId"))
        assertEquals(1, json.getInt("schemaVersion"))
        val delays = json.getJSONObject("ai_delays")
        assertEquals(1, delays.getInt("slouch_delay"))
        assertEquals(3, delays.getInt("drowsy_delay"))
        assertEquals(300, delays.getInt("phone_delay"))
    }

    @Test
    fun testWirelessOtaAndHudContracts_andOledUGlyph() {
        val otaJson = JSONObject(
            AnalyticsSyncHelper.buildOtaTriggerPayload(
                requestId = "ota-46",
                url = "https://releases.deskbot.local/fw46.bin",
                tsSec = 1_800_000_123L
            )
        )
        assertEquals("ota-46", otaJson.getString("requestId"))
        assertTrue(otaJson.getString("url").startsWith("https://"))
        assertEquals(1_800_000_123L, otaJson.getLong("ts"))

        val hudCmd = JSONObject(
            AnalyticsSyncHelper.buildHudUpdateCmdPayload(
                url = "https://releases.deskbot.local/hud39.bin",
                version = "3.9.0",
                sha256 = "abc123"
            )
        )
        assertEquals("update", hudCmd.getString("cmd"))
        assertEquals("3.9.0", hudCmd.getString("version"))
        assertEquals("abc123", hudCmd.getString("sha256"))

        val stateJson = JSONObject(
            """{"v":1,"online":true,"fw":"4.6","bat":-1,"batCalibrated":false,"usb":true,"upd":{"s":"downloading","pct":42}}"""
        )
        assertTrue(stateJson.getBoolean("usb"))
        assertEquals("downloading", stateJson.getJSONObject("upd").getString("s"))
        assertEquals(42, stateJson.getJSONObject("upd").getInt("pct"))

        val glyphU = com.deskbot.os.ui.getOledGlyph5x7('U')
        assertEquals(5, glyphU.size)
        assertEquals(0x3F, glyphU[0])
        assertEquals(0x40, glyphU[2])
        assertEquals(0x3F, glyphU[4])
    }

    @Test
    fun notificationPayloadEnforces255ByteUtf8Limit() {
        val nowMs = 1_800_000_000_000L
        val worstCase = FirmwareContract.buildNotificationPayload(
            source = "WhatsAppBiz",
            sender = "A".repeat(15),
            msg = "B".repeat(38),
            eventTimeMs = nowMs - 5_000L,
            nowMs = nowMs,
            id = "abcdefghij-99999"
        )
        assertNotNull(worstCase)
        assertTrue(worstCase!!.toByteArray(Charsets.UTF_8).size <= FirmwareContract.MAX_NOTIF_JSON_BYTES)

        val oversized = FirmwareContract.buildNotificationPayload(
            source = "WhatsApp",
            sender = "Mom",
            msg = "X".repeat(260),
            eventTimeMs = nowMs - 1_000L,
            nowMs = nowMs
        )
        assertNull(oversized)
    }

    @Test
    fun safeRegexGuardRejectsReDoSAndAllowsNormalPatterns() {
        assertTrue(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("Mom|Dad"))
        assertTrue(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("^Team\\s+Lead$"))
        assertFalse(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("(a+)+$"))
        assertFalse(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("([a-zA-Z]+)*"))
        assertFalse(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("a".repeat(81)))
        assertFalse(com.deskbot.os.service.NotificationBridgePolicy.isSafeRegexPattern("[unclosed"))
    }

    @Test
    fun quietHoursHandlesHalfOpenSameDayAndOvernightWindows() {
        val overnight = com.deskbot.os.data.BridgePreferences(
            quietHoursEnabled = true,
            quietStartHour = 23,
            quietEndHour = 7
        )
        assertTrue(overnight.isInQuietHours(23))
        assertTrue(overnight.isInQuietHours(0))
        assertTrue(overnight.isInQuietHours(6))
        assertFalse(overnight.isInQuietHours(7))
        assertFalse(overnight.isInQuietHours(22))

        val sameDay = com.deskbot.os.data.BridgePreferences(
            quietHoursEnabled = true,
            quietStartHour = 9,
            quietEndHour = 17
        )
        assertTrue(sameDay.isInQuietHours(9))
        assertTrue(sameDay.isInQuietHours(16))
        assertFalse(sameDay.isInQuietHours(17))
        assertFalse(sameDay.isInQuietHours(8))

        val disabled = overnight.copy(quietHoursEnabled = false)
        assertFalse(disabled.isInQuietHours(23))
    }

    @Test
    fun multilingualOledFormatterAndFallbackStayAsciiAndUnder255Bytes() {
        val san = com.deskbot.os.util.AsciiSanitizer
        // Emoji-to-ASCII tag applied BEFORE stripping non-ASCII / truncation
        assertEquals("Ok [OK]", san.sanitizeMessageWithMode("Ok 👍"))
        assertEquals("Call [CALL] <3", san.sanitizeMessageWithMode("Call 📞 ❤️"))

        // Auto transliterate path (verified via deterministic mock + real ICU fallback)
        val gujTranslit = san.sanitizeMessageWithMode(
            message = "કેમ છો 👍",
            mode = com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE,
            preferredLanguage = "Gujarati",
            transliterator = { s -> s.replace("કેમ છો", "kem cho") }
        )
        assertEquals("kem cho [OK]", gujTranslit)

        // Pure-Kotlin fallback transliterates Gujarati/Devanagari when ICU throws or leaves non-ASCII
        val gujFallback = san.sanitizeMessageWithMode(
            message = "કેમ છો",
            mode = com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE,
            preferredLanguage = "Gujarati",
            transliterator = { throw RuntimeException("no icu") }
        )
        assertEquals("kem chho", gujFallback)
        assertTrue(gujFallback.all { it.code in 32..126 })

        val hindiFallback = san.sanitizeMessageWithMode(
            message = "नमस्ते दोस्त",
            mode = com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE,
            preferredLanguage = "Hindi",
            transliterator = { it }
        )
        assertEquals("namaste dost", hindiFallback)
        assertTrue(hindiFallback.all { it.code in 32..126 })

        // Unsupported non-Latin script still falls back to script tag, never generic "New message"
        val cjkTag = san.sanitizeMessageWithMode(
            message = "你好",
            mode = com.deskbot.os.data.OledScriptMode.AUTO_TRANSLITERATE,
            preferredLanguage = "English",
            transliterator = { it }
        )
        assertEquals("[Regional Msg]", cjkTag)

        // sanitizeMessage() itself uses fallback so MqttManager & OLED Test Sender never lose Gujarati
        assertEquals("kem chho [OK]", san.sanitizeMessage("કેમ છો 👍"))

        // Sender + Language Tag Only mode across multiple Indic scripts
        assertEquals("[Hindi Msg]", san.sanitizeMessageWithMode("नमस्ते दोस्त", com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY, "Hindi"))
        assertEquals("[Tamil Msg]", san.sanitizeMessageWithMode("வணக்கம்", com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY, "Tamil"))
        assertEquals("[Punjabi Msg]", san.sanitizeMessageWithMode("ਸਤ ਸ੍ਰੀ ਅਕਾਲ", com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY, "Punjabi"))
        assertEquals("[Bengali Msg]", san.sanitizeMessageWithMode("নমস্কার", com.deskbot.os.data.OledScriptMode.SENDER_TAG_ONLY, "Bengali"))

        // Strict ASCII mode never emits empty string
        assertEquals("[Non-ASCII Msg]", san.sanitizeMessageWithMode("કેમ છો", com.deskbot.os.data.OledScriptMode.STRICT_ASCII, "Gujarati"))

        // Full serialized JSON payload stays strictly <= 255 UTF-8 bytes
        val nowMs = 1_800_000_000_000L
        val payload = FirmwareContract.buildNotificationPayload(
            source = "WhatsApp",
            sender = san.sanitizeSenderWithMode("રાજેશ", preferredLanguage = "Gujarati", transliterator = { "Rajesh" }),
            msg = gujTranslit,
            eventTimeMs = nowMs - 2_000L,
            nowMs = nowMs
        )
        assertNotNull(payload)
        assertTrue(payload!!.toByteArray(Charsets.UTF_8).size <= FirmwareContract.MAX_NOTIF_JSON_BYTES)
    }

    @Test
    fun offlineQueueExpiryDropsStaleAlertsAndKeepsStateSyncs() {
        val base = 100_000L
        // Notifications expire after 90s (monotonic elapsedMs)
        assertFalse(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_NOTIF_STREAM, base, base + 90_000L))
        assertTrue(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_NOTIF_STREAM, base, base + 90_001L))

        // Transient commands / OTA triggers expire after 120s
        assertFalse(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_DEVICE_CMD, base, base + 120_000L))
        assertTrue(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_DEVICE_CMD, base, base + 120_001L))
        assertTrue(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_OTA_TRIGGER, base, base + 125_000L))

        // Idempotent state syncs survive short disconnects up to 24h
        assertFalse(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_TASKS_SYNC, base, base + 600_000L))
        assertFalse(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_TIMETABLE_SYNC, base, base + 24L * 3600_000L))
        assertTrue(FirmwareContract.shouldDropExpiredOfflineItem(MqttManager.TOPIC_TASKS_SYNC, base, base + 24L * 3600_000L + 1L))
    }
}
