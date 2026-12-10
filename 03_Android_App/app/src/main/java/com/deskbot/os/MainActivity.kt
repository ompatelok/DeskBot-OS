package com.deskbot.os

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.work.*
import com.deskbot.os.data.*
import com.deskbot.os.service.BreathingOverlayService
import com.deskbot.os.service.DeskBotMqttService
import com.deskbot.os.service.StandaloneReminderScheduler
import com.deskbot.os.ui.AnalyticsViewModel
import com.deskbot.os.ui.AnalyticsViewModelFactory
import com.deskbot.os.ui.DotTabIcon
import com.deskbot.os.ui.DotWordmark
import com.deskbot.os.ui.OperatorAvatarPill
import com.deskbot.os.ui.ProfileSwitcherSheet
import com.deskbot.os.ui.TopThreeAppsDotMatrixCard
import com.deskbot.os.work.AppBudgetTrackingWorker
import com.deskbot.os.work.DailySummaryWorker
import com.deskbot.os.work.DataRetentionWorker
import com.deskbot.os.work.PurgeDiscoveredWorker
import com.deskbot.os.ui.DeskBotDotMatrixTheme
import com.deskbot.os.ui.DotMatrixColors
import com.deskbot.os.ui.DotMatrixType
import com.deskbot.os.ui.DotMatrixChip
import com.deskbot.os.ui.DotLed
import com.deskbot.os.ui.HomeScreen
import com.deskbot.os.ui.BridgeScreen
import com.deskbot.os.ui.DeskScreen
import com.deskbot.os.ui.ReportScreen
import com.deskbot.os.ui.OnboardingFlowScreen
import com.deskbot.os.ui.SettingsBottomSheet
import com.deskbot.os.util.AsciiSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

data class DeskTask(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val category: String = "FOCUS",
    val deadlineEpochMs: Long,
    val isCompleted: Boolean = false
)

data class AppUsageInfo(
    val appName: String,
    val packageName: String,
    val usageMillis: Long,
    val percentage: Float,
    var targetLimitMinutes: Int = 60
)

fun loadPersistedTasks(context: Context): List<DeskTask> {
    val prefs = context.getSharedPreferences("deskbot_tasks", Context.MODE_PRIVATE)
    val json = prefs.getString("tasks_json", null) ?: return listOf(
        DeskTask(title = "Review Deep Work Session", category = "FOCUS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 2),
        DeskTask(title = "Hydrate & Eye Ergonomics Reset", category = "WELLNESS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 8),
        DeskTask(title = "Submit DeskBot Hardware Sprint", category = "SPRINT", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 26)
    )
    return try {
        val array = JSONArray(json)
        val list = mutableListOf<DeskTask>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            list.add(
                DeskTask(
                    id = obj.getString("id"),
                    title = obj.getString("title"),
                    category = obj.getString("category"),
                    deadlineEpochMs = obj.getLong("deadline"),
                    isCompleted = obj.getBoolean("done")
                )
            )
        }
        if (list.isEmpty()) {
            listOf(
                DeskTask(title = "Review Deep Work Session", category = "FOCUS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 2),
                DeskTask(title = "Hydrate & Eye Ergonomics Reset", category = "WELLNESS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 8),
                DeskTask(title = "Submit DeskBot Hardware Sprint", category = "SPRINT", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 26)
            )
        } else list
    } catch (_: Exception) {
        listOf(
            DeskTask(title = "Review Deep Work Session", category = "FOCUS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 2),
            DeskTask(title = "Hydrate & Eye Ergonomics Reset", category = "WELLNESS", deadlineEpochMs = System.currentTimeMillis() + 3600_000L * 8)
        )
    }
}

fun savePersistedTasks(context: Context, tasks: List<DeskTask>) {
    try {
        val array = JSONArray()
        tasks.forEach { t ->
            val obj = JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("category", t.category)
                put("deadline", t.deadlineEpochMs)
                put("done", t.isCompleted)
            }
            array.put(obj)
        }
        context.getSharedPreferences("deskbot_tasks", Context.MODE_PRIVATE)
            .edit()
            .putString("tasks_json", array.toString())
            .apply()
    } catch (_: Exception) {}
}

/**
 * Builds JSON payload strictly adhering to ESP8266 DeskBot v4.5 firmware contract:
 * - Topic: deskbot/tasks/sync
 * - Max tasks: 6 (MAX_TASKS = 6)
 * - title: max 23 ASCII chars
 * - category: max 7 ASCII chars
 * - done: boolean
 */
fun buildTasksMqttPayload(tasks: List<DeskTask>, clear: Boolean = false): String {
    if (clear) {
        return JSONObject().apply { put("clear", true) }.toString()
    }
    val root = JSONObject()
    val array = JSONArray()
    tasks.take(6).forEach { t ->
        val obj = JSONObject().apply {
            put("title", copyAsciiLabel(AsciiSanitizer.sanitizeTaskTitle(t.title), "Task"))
            put("category", copyAsciiLabel(AsciiSanitizer.sanitizeTaskCategory(t.category), "FOCUS"))
            put("done", t.isCompleted)
        }
        array.put(obj)
    }
    root.put("tasks", array)
    return root.toString()
}

class MainActivity : ComponentActivity() {
    private lateinit var mqttManager: MqttManager
    private val shouldShowDailySummary = mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("SHOW_DAILY_SUMMARY", false)) {
            shouldShowDailySummary.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("SHOW_DAILY_SUMMARY", false) == true) {
            shouldShowDailySummary.value = true
        }

        mqttManager = MqttManager.getInstance(this).apply { connect() }
        PurgeDiscoveredWorker.enqueuePeriodicCleanup(applicationContext)

        // Schedule Daily Summary at 9:00 PM
        val now = Calendar.getInstance()
        val evening = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 21)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
        if (now.after(evening)) evening.add(Calendar.DAY_OF_MONTH, 1)
        val delayToEvening = evening.timeInMillis - now.timeInMillis

        val dailyRequest = PeriodicWorkRequestBuilder<DailySummaryWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayToEvening, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "DailySummary",
            ExistingPeriodicWorkPolicy.KEEP,
            dailyRequest
        )

        // Schedule 14-day Data Retention
        val retentionRequest = PeriodicWorkRequestBuilder<DataRetentionWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "DataRetention",
            ExistingPeriodicWorkPolicy.KEEP,
            retentionRequest
        )

        // Schedule Play Store-Compliant App Budget Tracker (~60s WorkManager chained + 15m backup)
        AppBudgetTrackingWorker.scheduleTracking(applicationContext)

        // Seed 1-month demo history ONLY in DEBUG builds when analytics tables are empty
        val appDatabase = DeskBotDatabase.getDatabase(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            com.deskbot.os.util.SampleDataSeeder.seedOneMonthHistoryIfDebugEmpty(applicationContext, appDatabase)
            mqttManager.refreshHydrationStreak()
        }

        setContent {
            val context = LocalContext.current
            val connectionState by mqttManager.connectionState.collectAsState()
            val posture by mqttManager.posture.collectAsState()
            val focusScore by mqttManager.focusScore.collectAsState()
            val isDndActive by mqttManager.isDndActive.collectAsState()

            val database = remember { DeskBotDatabase.getDatabase(applicationContext) }
            val consentManager = remember { ConsentManager(applicationContext) }
            val settingsManager = remember { SettingsManager(applicationContext) }
            val isConsentAcknowledged by consentManager.isConsentGranted.collectAsState(initial = true)
            val reminderSettings by settingsManager.reminderSettings.collectAsState(initial = ReminderSettings())

            val analyticsViewModel: AnalyticsViewModel = viewModel(
                factory = AnalyticsViewModelFactory(database)
            )
            val historyLogs by analyticsViewModel.historyLogs.collectAsState()
            val dailySummaries by analyticsViewModel.dailySummaries.collectAsState()
            val appLimitBreaks by analyticsViewModel.appLimitBreaks.collectAsState()

            LaunchedEffect(connectionState, reminderSettings) {
                StandaloneReminderScheduler.scheduleReminders(
                    context,
                    reminderSettings.eyeIntervalMin,
                    reminderSettings.waterIntervalMin
                )
                if (connectionState == ConnectionState.CONNECTED) {
                    mqttManager.publishIntervals(
                        reminderSettings.eyeIntervalMin,
                        reminderSettings.waterIntervalMin,
                        reminderSettings.buzzerEnabled
                    )
                }
            }

            val postNotifLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { isGranted ->
                if (isGranted) DeskBotMqttService.start(context)
            }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                        postNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        DeskBotMqttService.start(context)
                    }
                } else {
                    DeskBotMqttService.start(context)
                }
            }

            MainAppContainer(
                mqttManager = mqttManager,
                database = database,
                consentManager = consentManager,
                settingsManager = settingsManager,
                isConsentAcknowledged = isConsentAcknowledged,
                connectionState = connectionState,
                posture = posture,
                focusScore = focusScore,
                isDndActive = isDndActive,
                historyLogs = historyLogs,
                dailySummaries = dailySummaries,
                appLimitBreaks = appLimitBreaks,
                reminderSettings = reminderSettings,
                shouldShowDailySummary = shouldShowDailySummary
            )
        }
    }
}

private val BgDark = Color(0xFF07090E)
private val SurfaceDark = Color(0xFF0F131D)
private val SurfaceGradientEnd = Color(0xFF0A0C13)
private val BorderDark = Color(0xFF19202F)
private val TextPrimary = Color(0xFFEDEDEF)
private val TextMuted = Color(0xFF676E7E)
private val NeonGreen = Color(0xFFA3E635)
private val CoralRed = Color(0xFFF87171)
private val CyanAccent = Color(0xFF00F0FF)
private val AmberWarn = Color(0xFFFBBF24)

enum class NavScreen(val label: String) {
    HOME("HOME"),
    BRIDGE("BRIDGE"),
    DESK("DESK"),
    REPORT("REPORT")
}

@Composable
fun MainAppContainer(
    mqttManager: MqttManager,
    database: DeskBotDatabase,
    consentManager: ConsentManager,
    settingsManager: SettingsManager,
    isConsentAcknowledged: Boolean,
    connectionState: ConnectionState,
    posture: String,
    focusScore: Int,
    isDndActive: Boolean,
    historyLogs: List<PostureEntity>,
    dailySummaries: List<DailySummaryEntity>,
    appLimitBreaks: List<AppLimitBreakEvent> = emptyList(),
    reminderSettings: ReminderSettings,
    shouldShowDailySummary: MutableState<Boolean>
) {
    var currentScreen by remember { mutableStateOf(NavScreen.HOME) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val bridgePrefs by consentManager.bridgePreferences.collectAsState(
        initial = BridgePreferences(consentGranted = isConsentAcknowledged, onboardingCompleted = isConsentAcknowledged)
    )
    val deviceHeartbeat by mqttManager.deviceHeartbeat.collectAsState()
    val hydrationStreak by mqttManager.hydrationStreak.collectAsState()
    val waterCountToday by mqttManager.waterCountToday.collectAsState()
    val offlineQueueSize by mqttManager.offlineQueueSize.collectAsState()
    val transportLabel by mqttManager.transportLabel.collectAsState()
    val transportLatencyMs by mqttManager.transportLatencyMs.collectAsState()
    val aiDelaysState by mqttManager.aiDelaysState.collectAsState()
    val otaStatusState by mqttManager.otaStatusState.collectAsState()
    val hudState by mqttManager.hudState.collectAsState()
    var showPixelGrid by remember { mutableStateOf(false) }

    val profileDao = database.profileDao()
    val aiSessionLogDao = database.aiSessionLogDao()
    val profiles by profileDao.getAllProfiles().collectAsState(initial = emptyList())
    val activeProfileId by consentManager.activeProfileIdFlow.collectAsState(initial = "default")
    val activeProfile = remember(profiles, activeProfileId) {
        profiles.firstOrNull { it.profileId == activeProfileId } ?: profiles.firstOrNull()
    }

    val filterDao = database.filterDao()
    val rules by filterDao
        .getAllConversationsForPackagesAndProfile(listOf("com.whatsapp", "com.whatsapp.w4b"), activeProfileId)
        .collectAsState(initial = emptyList())
    val discoveredChats by filterDao
        .getDiscoveredConversations()
        .collectAsState(initial = emptyList())

    val tasks = remember {
        mutableStateListOf<DeskTask>().apply {
            addAll(loadPersistedTasks(context))
        }
    }
    val timetableEvents = remember {
        mutableStateListOf<DeskTimetableEvent>().apply {
            addAll(TimetableSyncManager.loadPersistedTimetable(context))
        }
    }

    var taskSyncJob by remember { mutableStateOf<Job?>(null) }
    var timetableSyncJob by remember { mutableStateOf<Job?>(null) }

    val scheduleTasksSync: (Boolean) -> Unit = { isClear ->
        savePersistedTasks(context, tasks)
        taskSyncJob?.cancel()
        taskSyncJob = scope.launch(Dispatchers.IO) {
            delay(300L)
            mqttManager.publishTaskSync(buildTasksMqttPayload(tasks, clear = isClear))
        }
    }

    val scheduleTimetableSync: (Boolean) -> Unit = { isClear ->
        TimetableSyncManager.savePersistedTimetable(context, timetableEvents)
        timetableSyncJob?.cancel()
        timetableSyncJob = scope.launch(Dispatchers.IO) {
            delay(300L)
            mqttManager.publishTimetableSync(
                TimetableSyncManager.buildMqttPayload(timetableEvents, clear = isClear)
            )
        }
    }

    var isNotifPermissionGranted by remember {
        mutableStateOf(
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isNotifPermissionGranted = NotificationManagerCompat
                    .getEnabledListenerPackages(context)
                    .contains(context.packageName)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(shouldShowDailySummary.value) {
        if (shouldShowDailySummary.value) {
            currentScreen = NavScreen.REPORT
            shouldShowDailySummary.value = false
        }
    }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showPrivacyPolicyDialog by remember { mutableStateOf(false) }
    var forceRedoOnboarding by remember { mutableStateOf(false) }

    DeskBotDotMatrixTheme(themeMode = reminderSettings.themeMode) {
        if (!bridgePrefs.onboardingCompleted || forceRedoOnboarding) {
            OnboardingFlowScreen(
                connectionState = connectionState,
                deviceHeartbeat = deviceHeartbeat,
                isNotifPermissionGranted = isNotifPermissionGranted,
                bridgePrefs = bridgePrefs,
                onRetryDeviceLink = {
                    mqttManager.forceReconnect()
                    Toast.makeText(context, "Listening for DeskBot heartbeat...", Toast.LENGTH_SHORT).show()
                },
                onGrantConsentAndOpenSettings = {
                    scope.launch {
                        consentManager.recordConsentGranted()
                        if (!isNotifPermissionGranted) {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    }
                },
                onToggleWhatsAppPersonal = { allow ->
                    scope.launch { consentManager.setAllowWhatsAppPersonal(allow) }
                },
                onToggleWhatsAppBusiness = { allow ->
                    scope.launch { consentManager.setAllowWhatsAppBusiness(allow) }
                },
                onFinishOnboarding = { chosenMode ->
                    scope.launch {
                        if (chosenMode == AllowlistMode.ALL_CHATS) {
                            consentManager.confirmAllChatsMode()
                        } else {
                            consentManager.setAllowlistMode(AllowlistMode.ONLY_MY_CHATS)
                        }
                        consentManager.setOnboardingCompleted(true)
                        forceRedoOnboarding = false
                    }
                }
            )
        } else {
            val isOnline = connectionState == ConnectionState.CONNECTED
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                containerColor = DotMatrixColors.Bg,
                topBar = {
                    // 56dp Top Bar: DESKBOT wordmark left, device status chip center/right, âš™ Settings trigger right
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(56.dp),
                        color = DotMatrixColors.Bg,
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OperatorAvatarPill(
                                        displayName = activeProfile?.displayName ?: "Om Kasvala",
                                        isOnline = isOnline,
                                        onClick = { showProfileSheet = true }
                                    )
                                    DotWordmark(
                                        text = "DESKBOT",
                                        dotSize = 2.dp,
                                        dotGap = 0.8.dp,
                                        charGap = 2.5.dp,
                                        color = DotMatrixColors.TextPrimary
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // 8dp status dot + ring (tap refreshes; long-press shows FW + latency)
                                    @OptIn(ExperimentalFoundationApi::class)
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .border(
                                                1.dp,
                                                if (isOnline) DotMatrixColors.AccentBorder else DotMatrixColors.HairlineStrong,
                                                CircleShape
                                            )
                                            .combinedClickable(
                                                onClick = {
                                                    mqttManager.forceReconnect()
                                                    Toast.makeText(context, "Refreshing DeskBot link...", Toast.LENGTH_SHORT).show()
                                                },
                                                onLongClick = {
                                                    val fw = deviceHeartbeat?.fwVersion ?: "4.5"
                                                    val lat = if (transportLatencyMs > 0) "${transportLatencyMs}ms" else "--ms"
                                                    Toast.makeText(context, "FW $fw Â· $lat", Toast.LENGTH_SHORT).show()
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        DotLed(isOnline = isOnline, size = 8.dp)
                                    }

                                    IconButton(
                                        onClick = { showSettingsSheet = true },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Settings,
                                            contentDescription = "Settings",
                                            tint = DotMatrixColors.TextPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
                        }
                    }
                },
                bottomBar = {
                    // Clean 4-destination text-first bottom bar (HOME / BRIDGE / DESK / REPORT) with 6dp #00F0FF dot above active label
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = DotMatrixColors.Bg,
                        shadowElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = DotMatrixColors.Hairline, thickness = 1.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(64.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                NavScreen.entries.forEach { screen ->
                                    val isSelected = currentScreen == screen
                                    val tint = if (isSelected) DotMatrixColors.Accent else DotMatrixColors.TextInactive
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clickable { currentScreen = screen },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        DotTabIcon(
                                            tabIndex = screen.ordinal,
                                            color = tint,
                                            dotSize = 2.2.dp,
                                            dotGap = 1.dp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = screen.label,
                                            style = DotMatrixType.ChipLabel.copy(
                                                color = tint,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        // 3x1 dot indicator
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            modifier = Modifier.height(3.dp)
                                        ) {
                                            if (isSelected) {
                                                repeat(3) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(2.5.dp)
                                                            .clip(CircleShape)
                                                            .background(DotMatrixColors.Accent)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (currentScreen) {
                        NavScreen.HOME -> HomeScreen(
                            connectionState = connectionState,
                            posture = posture,
                            focusScore = focusScore,
                            hydrationStreak = hydrationStreak,
                            waterCountToday = waterCountToday,
                            reminderSettings = reminderSettings,
                            bridgePrefs = bridgePrefs,
                            isNotifPermissionGranted = isNotifPermissionGranted,
                            tasks = tasks,
                            timetableEvents = timetableEvents,
                            deviceHeartbeat = deviceHeartbeat,
                            transportLabel = transportLabel,
                            latencyMs = transportLatencyMs,
                            showPixelGrid = showPixelGrid,
                            topAppsSlot = {
                                TopThreeAppsDotMatrixCard(database = database)
                            },
                            onNavigateToReport = { currentScreen = NavScreen.REPORT },
                            onOpenSettings = { showSettingsSheet = true },
                            onRefreshConnection = {
                                mqttManager.forceReconnect()
                                Toast.makeText(context, "Refreshing telemetry...", Toast.LENGTH_SHORT).show()
                            },
                            onNavigateToBridge = { currentScreen = NavScreen.BRIDGE },
                            onNavigateToDesk = { currentScreen = NavScreen.DESK }
                        )

                        NavScreen.BRIDGE -> BridgeScreen(
                            connectionState = connectionState,
                            isNotifPermissionGranted = isNotifPermissionGranted,
                            bridgePrefs = bridgePrefs,
                            rules = rules,
                            discoveredChats = discoveredChats,
                            onRequestEnablePermission = {
                                scope.launch {
                                    consentManager.recordConsentGranted()
                                    if (!isNotifPermissionGranted) {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    }
                                }
                            },
                            onToggleBridgeEnabled = { enabled ->
                                scope.launch { consentManager.setBridgeEnabled(enabled) }
                            },
                            onPauseBridgeUntil = { untilMs ->
                                scope.launch { consentManager.pauseBridgeUntil(untilMs) }
                            },
                            onToggleGlobalHideText = { hide ->
                                scope.launch { consentManager.setGlobalHideMessageText(hide) }
                            },
                            onToggleWhatsAppPersonal = { allow ->
                                scope.launch { consentManager.setAllowWhatsAppPersonal(allow) }
                            },
                            onToggleWhatsAppBusiness = { allow ->
                                scope.launch { consentManager.setAllowWhatsAppBusiness(allow) }
                            },
                            onSelectAllowlistMode = { mode ->
                                scope.launch { consentManager.setAllowlistMode(mode) }
                            },
                            onConfirmAllChatsMode = {
                                scope.launch { consentManager.confirmAllChatsMode() }
                            },
                            onUpsertRule = { rule ->
                                scope.launch(Dispatchers.IO) {
                                    filterDao.upsertSelectedConversation(rule.copy(profileId = activeProfileId))
                                    filterDao.removeDiscovered(rule.conversationTitle)
                                }
                            },
                            onToggleRuleEnabled = { id, enabled ->
                                scope.launch(Dispatchers.IO) { filterDao.updateEnabled(id, enabled) }
                            },
                            onToggleRuleHidePreview = { id, hide ->
                                scope.launch(Dispatchers.IO) { filterDao.updateHidePreview(id, hide) }
                            },
                            onUpdateRuleNickname = { id, nick ->
                                scope.launch(Dispatchers.IO) { filterDao.updateNickname(id, nick) }
                            },
                            onMuteRule = { id, muted ->
                                scope.launch(Dispatchers.IO) { filterDao.updateMuted(id, muted, !muted) }
                            },
                            onDeleteRule = { rule ->
                                scope.launch(Dispatchers.IO) { filterDao.deleteSelectedConversation(rule) }
                            },
                            onAllowDiscovered = { discovered, nick ->
                                scope.launch(Dispatchers.IO) {
                                    filterDao.upsertSelectedConversation(
                                        SelectedConversation(
                                            appPackage = discovered.appPackage,
                                            conversationTitle = discovered.conversationTitle,
                                            customNickname = nick,
                                            matchType = "exact",
                                            isEnabled = true,
                                            isMuted = false,
                                            isGroup = discovered.isGroup,
                                            profileId = activeProfileId
                                        )
                                    )
                                    filterDao.removeDiscovered(discovered.conversationTitle)
                                }
                            },
                            onMuteDiscovered = { discovered ->
                                scope.launch(Dispatchers.IO) {
                                    filterDao.upsertSelectedConversation(
                                        SelectedConversation(
                                            appPackage = discovered.appPackage,
                                            conversationTitle = discovered.conversationTitle,
                                            matchType = "exact",
                                            isEnabled = false,
                                            isMuted = true,
                                            isGroup = discovered.isGroup
                                        )
                                    )
                                    filterDao.removeDiscovered(discovered.conversationTitle)
                                }
                            },
                            onDismissDiscovered = { title ->
                                scope.launch(Dispatchers.IO) { filterDao.removeDiscovered(title) }
                            },
                            onClearRulesAndNicknames = {
                                scope.launch(Dispatchers.IO) {
                                    filterDao.clearAllSelectedConversations()
                                    filterDao.clearAllDiscovered()
                                }
                                Toast.makeText(context, "Cleared all rules & nicknames", Toast.LENGTH_SHORT).show()
                            },
                            onSendTestAlert = { sender, msg ->
                                mqttManager.publishLiveNotification(
                                    source = "WhatsApp",
                                    sender = sender,
                                    msg = if (bridgePrefs.globalHideMessageText) "New message" else msg,
                                    ts = System.currentTimeMillis() / 1000L
                                )
                                Toast.makeText(context, "Test alert dispatched (QoS 0)", Toast.LENGTH_SHORT).show()
                            },
                            showPixelGrid = showPixelGrid
                        )

                        NavScreen.DESK -> DeskScreen(
                            connectionState = connectionState,
                            offlineQueueSize = offlineQueueSize,
                            tasks = tasks,
                            timetableEvents = timetableEvents,
                            onToggleTask = { task, done ->
                                val idx = tasks.indexOfFirst { it.id == task.id }
                                if (idx != -1) {
                                    tasks[idx] = task.copy(isCompleted = done)
                                    scheduleTasksSync(false)
                                }
                            },
                            onSaveTask = { task ->
                                val idx = tasks.indexOfFirst { it.id == task.id }
                                if (idx != -1) tasks[idx] = task else tasks.add(task)
                                scheduleTasksSync(false)
                            },
                            onDeleteTask = { task ->
                                tasks.removeAll { it.id == task.id }
                                scheduleTasksSync(tasks.isEmpty())
                            },
                            onClearTasks = {
                                tasks.clear()
                                scheduleTasksSync(true)
                                Toast.makeText(context, "Cleared tasks on DeskBot", Toast.LENGTH_SHORT).show()
                            },
                            onSaveTimetableEvent = { ev ->
                                val idx = timetableEvents.indexOfFirst { it.id == ev.id }
                                if (idx != -1) {
                                    timetableEvents[idx] = ev
                                } else if (timetableEvents.size < 10) {
                                    timetableEvents.add(ev)
                                } else {
                                    Toast.makeText(context, "Max 10 scheduled events", Toast.LENGTH_SHORT).show()
                                }
                                scheduleTimetableSync(false)
                            },
                            onToggleTimetableEvent = { ev, enabled ->
                                val idx = timetableEvents.indexOfFirst { it.id == ev.id }
                                if (idx != -1) {
                                    timetableEvents[idx] = ev.copy(isEnabled = enabled)
                                    scheduleTimetableSync(false)
                                }
                            },
                            onDeleteTimetableEvent = { ev ->
                                timetableEvents.removeAll { it.id == ev.id }
                                scheduleTimetableSync(timetableEvents.isEmpty())
                            },
                            onClearTimetable = {
                                timetableEvents.clear()
                                scheduleTimetableSync(true)
                                Toast.makeText(context, "Cleared timetable on DeskBot", Toast.LENGTH_SHORT).show()
                            },
                            showPixelGrid = showPixelGrid
                        )

                        NavScreen.REPORT -> ReportScreen(
                            historyLogs = historyLogs,
                            dailySummaries = dailySummaries,
                            hydrationStreak = hydrationStreak,
                            waterCountToday = waterCountToday,
                            latencyMs = transportLatencyMs,
                            appLimitBreaks = appLimitBreaks
                        )
                    }

                    if (showSettingsSheet) {
                        SettingsBottomSheet(
                            reminderSettings = reminderSettings,
                            isDndActive = isDndActive,
                            onDismiss = { showSettingsSheet = false },
                            onUpdateEyeInterval = { min -> scope.launch { settingsManager.updateEyeInterval(min) } },
                            onUpdateWaterInterval = { min -> scope.launch { settingsManager.updateWaterInterval(min) } },
                            onToggleBuzzer = { en -> scope.launch { settingsManager.setBuzzerEnabled(en) } },
                            onToggleDnd = { dnd -> mqttManager.publishDND(dnd) },
                            onToggleContrast = { high ->
                                mqttManager.publishDeviceCmd(if (high) "contrast_high" else "contrast_low")
                            },
                            onRedoSetup = { forceRedoOnboarding = true },
                            onOpenPrivacyPolicy = { showPrivacyPolicyDialog = true },
                            deviceHeartbeat = deviceHeartbeat,
                            onTriggerOta = {
                                mqttManager.triggerOtaWindow()
                                Toast.makeText(context, "OTA 10m window requested on DeskBot", Toast.LENGTH_SHORT).show()
                            },
                            showPixelGrid = showPixelGrid,
                            onTogglePixelGrid = { showPixelGrid = it },
                            themeMode = reminderSettings.themeMode,
                            onSelectThemeMode = { mode -> scope.launch { settingsManager.setThemeMode(mode) } },
                            aiDelaysState = aiDelaysState,
                            onApplyAiDelays = { slouch, drowsy, phone ->
                                mqttManager.publishAiDelaysSet(slouch, drowsy, phone)
                                Toast.makeText(context, "Sending AI delays to PC...", Toast.LENGTH_SHORT).show()
                            },
                            otaStatusState = otaStatusState,
                            hudState = hudState,
                            onTriggerHudUpdate = {
                                mqttManager.triggerHudUpdate()
                                Toast.makeText(context, "PC HUD update command sent", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }

                    if (showProfileSheet) {
                        ProfileSwitcherSheet(
                            profiles = profiles,
                            activeProfileId = activeProfileId,
                            onDismiss = { showProfileSheet = false },
                            onSelectProfile = { pid ->
                                scope.launch { consentManager.setActiveProfileId(pid) }
                            },
                            onAddProfile = { name ->
                                scope.launch(Dispatchers.IO) {
                                    val newId = "op_" + java.util.UUID.randomUUID().toString().take(8)
                                    profileDao.upsertProfile(
                                        OperatorProfileEntity(
                                            profileId = newId,
                                            displayName = name,
                                            legacyAiUserName = name
                                        )
                                    )
                                    consentManager.setActiveProfileId(newId)
                                }
                            },
                            onRenameProfile = { profile, newName, newAlias ->
                                scope.launch(Dispatchers.IO) {
                                    profileDao.upsertProfile(
                                        profile.copy(
                                            displayName = newName,
                                            legacyAiUserName = newAlias,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    )
                                    if (newAlias.isNotBlank()) {
                                        profileDao.upsertAlias(ProfileAliasEntity(alias = newAlias, profileId = profile.profileId))
                                    }
                                }
                            },
                            onDeleteProfile = { profile, deleteLogs ->
                                scope.launch(Dispatchers.IO) {
                                    if (deleteLogs) {
                                        aiSessionLogDao.deleteForProfile(profile.profileId)
                                    } else {
                                        aiSessionLogDao.unassignProfile(profile.profileId)
                                    }
                                    filterDao.clearSelectedConversationsForProfile(profile.profileId)
                                    profileDao.deleteAliasesForProfile(profile.profileId)
                                    profileDao.deleteProfile(profile.profileId)
                                }
                            }
                        )
                    }

                    if (showPrivacyPolicyDialog) {
                        PrivacyPolicyDialog(onDismiss = { showPrivacyPolicyDialog = false })
                    }
                }
            }
        }
    }
}

@Composable
fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.85f)
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF08090C)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PRIVACY POLICY // DESKBOT OS", fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = CyanAccent)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Effective Date: September 2026\n\n" +
                                "1. OVERVIEW\n" +
                                "DeskBot OS mirrors posture metrics and approved WhatsApp notifications to an ESP8266 + SH1106 OLED desk hardware terminal.\n\n" +
                                "2. DATA PROCESSING\n" +
                                "â€¢ Notification Content: Only messages from WhatsApp chats you select in the allowlist are forwarded. All other notifications are dropped instantly in memory.\n" +
                                "â€¢ Zero Remote Storage: Messages and posture logs are signed using AWS SigV4 and relayed ephemerally. No remote profiling or central database is maintained.\n" +
                                "â€¢ Local Persistence: Whitelist filters, app usage limits, and session stats are stored exclusively in your device's local Room database.\n\n" +
                                "3. USER CONTROLS\n" +
                                "Permissions can be revoked at any time via Android System Settings.",
                        color = Color(0xFFB0B7C3),
                        fontSize = 11.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B202A)),
                    shape = RoundedCornerShape(8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f))
                ) {
                    Text("CLOSE", color = CyanAccent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun NotificationConsentDisclosureDialog(
    onDismiss: () -> Unit,
    onAccept: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF08090C)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(imageVector = Icons.Default.Info, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(40.dp))
                Text("Data Access Disclosure", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text(
                    text = "DeskBot OS requires Notification Access strictly to forward messages from approved WhatsApp chats to your desk OLED.\n\n" +
                            "â€¢ Granular Whitelist: Only chats you explicitly allow are forwarded.\n" +
                            "â€¢ Zero Profiling: Notifications are never stored remotely or analyzed.\n" +
                            "â€¢ Instant Control: Revoke permissions anytime in settings.",
                    color = Color(0xFFB0B7C3),
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("DECLINE", color = Color.White, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onAccept,
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("AGREE & CONTINUE", color = Color.Black, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
fun UsageAccessConsentDisclosureDialog(
    onDismiss: () -> Unit,
    onAccept: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight()
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF08090C)
        ) {
            Column(
                modifier = Modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(imageVector = Icons.Default.Info, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(40.dp))
                Text("Usage Access Disclosure", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Text(
                    text = "DeskBot OS requires Usage Access (PACKAGE_USAGE_STATS) to track screen time for your configured daily app budgets.\n\n" +
                            "â€¢ On-Device Evaluation: App usage statistics are queried locally and never transmitted externally.\n" +
                            "â€¢ Budget Enforcement: Triggers the Breathing Break overlay when you exceed your set daily focus limit.\n" +
                            "â€¢ Zero Profiling: Browsing activity, app content, and private data are never accessed or logged.\n" +
                            "â€¢ Instant Control: You can revoke Usage Access at any time in Android Settings.",
                    color = Color(0xFFB0B7C3),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("DECLINE", color = Color.White, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onAccept,
                        colors = ButtonDefaults.buttonColors(containerColor = CyanAccent),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("AGREE & GRANT", color = Color.Black, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

