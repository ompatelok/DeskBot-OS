package com.deskbot.os.ui

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.deskbot.os.AppUsageInfo
import com.deskbot.os.UsageAccessConsentDisclosureDialog
import com.deskbot.os.data.AppBlockingRule
import com.deskbot.os.data.DeskBotDatabase
import com.deskbot.os.service.BreathingOverlayService
import com.deskbot.os.service.OverlayBreathingContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/**
 * Pure, unit-testable helper for filtering and ranking top 3 foreground apps.
 */
object AppUsageHelper {
    private val IGNORED_PACKAGES = setOf(
        "com.google.android.googlequicksearchbox",
        "com.android.systemui",
        "android",
        "com.android.settings",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.inputmethod.latin"
    )

    fun selectTopThreeApps(
        usageMap: Map<String, Long>,
        selfPackage: String
    ): List<Pair<String, Long>> {
        return usageMap.entries
            .filter { (pkg, duration) ->
                duration > 5_000L &&
                    pkg != selfPackage &&
                    !IGNORED_PACKAGES.contains(pkg) &&
                    !pkg.contains("launcher", ignoreCase = true) &&
                    !pkg.contains("systemui", ignoreCase = true) &&
                    !pkg.contains("inputmethod", ignoreCase = true)
            }
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key to it.value }
    }

    fun formatDuration(usageMillis: Long): String {
        val hours = usageMillis / (1000L * 60L * 60L)
        val mins = (usageMillis / (1000L * 60L)) % 60L
        return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
    }
}

/**
 * Tactile Dot Matrix card displaying today's Top 3 most-used apps with configurable
 * daily focus budgets backed by Room ([AppBlockingRule]) and [UsageStatsManager].
 */
@Composable
fun TopThreeAppsDotMatrixCard(
    database: DeskBotDatabase,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val ruleDao = remember(database) { database.appBlockingRuleDao() }

    var topApps by remember { mutableStateOf<List<AppUsageInfo>>(emptyList()) }
    var hasUsagePermission by remember { mutableStateOf(false) }
    var showUsageDisclosure by remember { mutableStateOf(false) }
    var showInAppBreathingPreview by remember { mutableStateOf(false) }
    var appToEditLimit by remember { mutableStateOf<AppUsageInfo?>(null) }

    fun checkUsagePermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    suspend fun queryTopApps() {
        withContext(Dispatchers.IO) {
            val granted = checkUsagePermission()
            withContext(Dispatchers.Main) { hasUsagePermission = granted }
            if (!granted) return@withContext

            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return@withContext
            val cal = Calendar.getInstance()
            val endTime = cal.timeInMillis
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val startTime = cal.timeInMillis

            val usageMap = mutableMapOf<String, Long>()
            try {
                val aggregated = usm.queryAndAggregateUsageStats(startTime, endTime)
                for ((pkg, stats) in aggregated) {
                    if (stats.totalTimeInForeground > 0L) {
                        usageMap[pkg] = stats.totalTimeInForeground
                    }
                }
            } catch (e: Exception) {
                Log.e("DeskBotOS", "Error querying queryAndAggregateUsageStats", e)
            }

            try {
                val events = usm.queryEvents(startTime, endTime)
                val event = UsageEvents.Event()
                val resumeTimes = mutableMapOf<String, Long>()
                while (events.hasNextEvent()) {
                    events.getNextEvent(event)
                    val pkg = event.packageName ?: continue
                    val t = event.timeStamp
                    if (t < startTime || t > endTime) continue

                    when (event.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED -> resumeTimes[pkg] = t
                        UsageEvents.Event.ACTIVITY_PAUSED,
                        UsageEvents.Event.ACTIVITY_STOPPED -> {
                            val resumeT = resumeTimes.remove(pkg)
                            if (resumeT != null) {
                                val duration = t - maxOf(resumeT, startTime)
                                if (duration > 0 && !usageMap.containsKey(pkg)) {
                                    usageMap[pkg] = (usageMap[pkg] ?: 0L) + duration
                                }
                            }
                        }
                    }
                }
                for ((pkg, resumeT) in resumeTimes) {
                    val duration = endTime - maxOf(resumeT, startTime)
                    if (duration > 0) {
                        usageMap[pkg] = maxOf(usageMap[pkg] ?: 0L, duration)
                    }
                }
            } catch (e: Exception) {
                Log.e("DeskBotOS", "Error querying UsageEvents", e)
            }

            val topAggregated = AppUsageHelper.selectTopThreeApps(usageMap, context.packageName)
            val totalTopMillis = topAggregated.sumOf { it.second }.coerceAtLeast(1L)
            val pm = context.packageManager

            val formattedList = topAggregated.map { (pkg, duration) ->
                val cleanName = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) {
                    pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }
                }
                val existingRule = ruleDao.getRuleForPackage(pkg)
                val limitVal = existingRule?.dailyBudgetMinutes ?: 60

                AppUsageInfo(
                    appName = cleanName,
                    packageName = pkg,
                    usageMillis = duration,
                    percentage = (duration.toFloat() / totalTopMillis.toFloat()).coerceIn(0.1f, 1.0f),
                    targetLimitMinutes = limitVal
                )
            }

            withContext(Dispatchers.Main) {
                topApps = formattedList
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { queryTopApps() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasUsagePermission) {
        while (true) {
            queryTopApps()
            delay(8000L)
        }
    }

    DotMatrixCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("TOP 3 APPS // TODAY", style = DotMatrixType.SectionTitle)
                Text("TAP APP TO SET LIMIT", style = DotMatrixType.RowMeta)
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(DotMatrixColors.AccentTint)
                    .border(1.dp, DotMatrixColors.Accent.copy(alpha = 0.5f), CircleShape)
                    .clickable {
                        if (Settings.canDrawOverlays(context)) {
                            val intent = Intent(context, BreathingOverlayService::class.java).apply {
                                putExtra("TRIGGER_REASON", "MINDFUL PAUSE // PREVIEW")
                                putExtra("APP_CONTEXT", "Manual breathing reset")
                            }
                            ContextCompat.startForegroundService(context, intent)
                        } else {
                            showInAppBreathingPreview = true
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "TRY BREATHING",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Accent)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (!hasUsagePermission) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Grant Usage Access to track today's top 3 distraction apps",
                    style = DotMatrixType.RowMeta
                )
                Button(
                    onClick = { showUsageDisclosure = true },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DotMatrixColors.Accent,
                        contentColor = DotMatrixColors.OnAccent
                    )
                ) {
                    Text(
                        text = "GRANT ACCESS",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent)
                    )
                }
            }
        } else if (topApps.isEmpty()) {
            Text(
                text = "Compiling device application telemetry...",
                style = DotMatrixType.RowMeta
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                topApps.forEachIndexed { index, app ->
                    val totalMinutes = (app.usageMillis / (1000L * 60L)).toInt()
                    val isOverLimit = totalMinutes >= app.targetLimitMinutes
                    val rankColor = when {
                        isOverLimit -> DotMatrixColors.Bad
                        index == 0 -> DotMatrixColors.Accent
                        index == 1 -> DotMatrixColors.Ok
                        else -> DotMatrixColors.Warn
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { appToEditLimit = app }
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(rankColor.copy(alpha = 0.16f))
                                        .border(1.dp, rankColor.copy(alpha = 0.5f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = DotMatrixType.ChipLabel.copy(color = rankColor, fontSize = 9.sp)
                                    )
                                }
                                Text(
                                    text = app.appName,
                                    style = DotMatrixType.RowTitle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${AppUsageHelper.formatDuration(app.usageMillis)} / ${app.targetLimitMinutes}m",
                                style = DotMatrixType.RowMeta.copy(color = rankColor)
                            )
                        }

                        LinearProgressIndicator(
                            progress = {
                                (totalMinutes.toFloat() / app.targetLimitMinutes.coerceAtLeast(1).toFloat())
                                    .coerceIn(0f, 1f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = rankColor,
                            trackColor = DotMatrixColors.Raised
                        )
                    }
                }

                if (!Settings.canDrawOverlays(context)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(DotMatrixColors.Raised)
                            .border(1.dp, DotMatrixColors.Warn.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                            .clickable {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "DISPLAY OVERLAY REQUIRED",
                                style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Warn)
                            )
                            Text(
                                text = "Needed for 60s breathing break takeover",
                                style = DotMatrixType.RowMeta
                            )
                        }
                        Text(
                            text = "ENABLE ->",
                            style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Warn)
                        )
                    }
                }
            }
        }
    }

    appToEditLimit?.let { targetApp ->
        var limitInput by remember(targetApp) { mutableStateOf(targetApp.targetLimitMinutes.toString()) }
        Dialog(
            onDismissRequest = { appToEditLimit = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .wrapContentHeight()
                    .padding(16.dp),
                shape = RoundedCornerShape(DotMatrixSpacing.CardRadius),
                color = DotMatrixColors.Raised,
                border = androidx.compose.foundation.BorderStroke(1.dp, DotMatrixColors.Hairline)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "DAILY LIMIT // ${targetApp.appName.uppercase()}",
                        style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = limitInput,
                        onValueChange = { limitInput = it.filter { c -> c.isDigit() } },
                        label = { Text("Daily Budget (Minutes)", style = DotMatrixType.RowMeta) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DotMatrixColors.Accent,
                            unfocusedBorderColor = DotMatrixColors.Hairline,
                            focusedTextColor = DotMatrixColors.TextPrimary,
                            unfocusedTextColor = DotMatrixColors.TextPrimary,
                            cursorColor = DotMatrixColors.Accent
                        )
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { appToEditLimit = null }) {
                            Text("CANCEL", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextSecondary))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val configured = (limitInput.toIntOrNull() ?: targetApp.targetLimitMinutes)
                                    .coerceIn(1, 1440)
                                topApps = topApps.map {
                                    if (it.packageName == targetApp.packageName) {
                                        it.copy(targetLimitMinutes = configured)
                                    } else {
                                        it
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    ruleDao.upsertRule(
                                        AppBlockingRule(
                                            packageName = targetApp.packageName,
                                            appName = targetApp.appName,
                                            dailyBudgetMinutes = configured
                                        )
                                    )
                                    queryTopApps()
                                }
                                appToEditLimit = null
                                Toast.makeText(context, "Saved: ${configured}m budget", Toast.LENGTH_SHORT).show()
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DotMatrixColors.Accent,
                                contentColor = DotMatrixColors.OnAccent
                            )
                        ) {
                            Text("SAVE", style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent))
                        }
                    }
                }
            }
        }
    }

    if (showUsageDisclosure) {
        UsageAccessConsentDisclosureDialog(
            onDismiss = { showUsageDisclosure = false },
            onAccept = {
                showUsageDisclosure = false
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        )
    }

    if (showInAppBreathingPreview) {
        Dialog(
            onDismissRequest = { showInAppBreathingPreview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            OverlayBreathingContent(
                reason = "MINDFUL PAUSE // PREVIEW",
                appContextText = "Enable Display Overlay for cross-app breaks",
                onDone = { showInAppBreathingPreview = false },
                onSnooze2Min = { showInAppBreathingPreview = false },
                onDismiss = { showInAppBreathingPreview = false }
            )
        }
    }
}
