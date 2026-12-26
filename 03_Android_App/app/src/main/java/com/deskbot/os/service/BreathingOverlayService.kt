package com.deskbot.os.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.deskbot.os.MainActivity
import com.deskbot.os.R
import com.deskbot.os.data.DeskBotDatabase
import com.deskbot.os.ui.DotMatrixColors
import com.deskbot.os.ui.DotMatrixSpacing
import com.deskbot.os.ui.DotMatrixType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

enum class BreathingPattern(
    val label: String,
    val inhaleSec: Int,
    val holdSec: Int,
    val exhaleSec: Int,
    val restSec: Int
) {
    BOX_4444("4-4-4-4 BOX", 4, 4, 4, 4),
    CALM_446("4-4-6 CALM", 4, 4, 6, 2);

    val cycleDurationSec: Int
        get() = inhaleSec + holdSec + exhaleSec + restSec
}

enum class BreathingPhase(val label: String, val cue: String) {
    INHALE("INHALE", "Expand lungs slowly"),
    HOLD("HOLD", "Keep shoulders relaxed"),
    EXHALE("EXHALE", "Release jaw & spine"),
    REST("REST", "Pause in stillness")
}

data class BreathingTickState(
    val phase: BreathingPhase,
    val phaseSecondsLeft: Int,
    val phaseDurationSec: Int,
    val cycleIndex: Int,
    val totalCycles: Int,
    val overallProgress: Float,
    val isComplete: Boolean
)

/**
 * Pure, unit-testable state machine for guided breathing cycles.
 */
object BreathingExerciseEngine {
    fun computeTickState(
        elapsedSeconds: Int,
        pattern: BreathingPattern,
        totalCycles: Int = 3
    ): BreathingTickState {
        val totalDuration = (pattern.cycleDurationSec * totalCycles).coerceAtLeast(1)
        val clampedElapsed = elapsedSeconds.coerceIn(0, totalDuration)
        if (clampedElapsed >= totalDuration) {
            return BreathingTickState(
                phase = BreathingPhase.REST,
                phaseSecondsLeft = 0,
                phaseDurationSec = pattern.restSec,
                cycleIndex = totalCycles,
                totalCycles = totalCycles,
                overallProgress = 1f,
                isComplete = true
            )
        }

        val cycleLen = pattern.cycleDurationSec
        val cycleIdx = (clampedElapsed / cycleLen) + 1
        val inCycle = clampedElapsed % cycleLen

        val (phase, phaseStart, phaseLen) = when {
            inCycle < pattern.inhaleSec ->
                Triple(BreathingPhase.INHALE, 0, pattern.inhaleSec)
            inCycle < pattern.inhaleSec + pattern.holdSec ->
                Triple(BreathingPhase.HOLD, pattern.inhaleSec, pattern.holdSec)
            inCycle < pattern.inhaleSec + pattern.holdSec + pattern.exhaleSec ->
                Triple(BreathingPhase.EXHALE, pattern.inhaleSec + pattern.holdSec, pattern.exhaleSec)
            else ->
                Triple(
                    BreathingPhase.REST,
                    pattern.inhaleSec + pattern.holdSec + pattern.exhaleSec,
                    pattern.restSec
                )
        }

        val offsetInPhase = inCycle - phaseStart
        val secondsLeft = (phaseLen - offsetInPhase).coerceAtLeast(1)
        val progress = clampedElapsed.toFloat() / totalDuration.toFloat()

        return BreathingTickState(
            phase = phase,
            phaseSecondsLeft = secondsLeft,
            phaseDurationSec = phaseLen,
            cycleIndex = cycleIdx,
            totalCycles = totalCycles,
            overallProgress = progress.coerceIn(0f, 1f),
            isComplete = false
        )
    }
}

class BreathingOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    companion object {
        private const val TAG = "BreathingOverlayService"
        private const val CHANNEL_ID = "DESKBOT_BREATHING_PAUSE"
        private const val FOREGROUND_NOTIF_ID = 5099
        private const val COOLDOWN_MS = 300_000L
        private const val SNOOZE_MS = 120_000L

        @Volatile
        var isOverlayActive: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private var composeView: ComposeView? = null
    private var activePackageName: String? = null
    private var snoozeRequested: Boolean = false
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val triggerReason = intent?.getStringExtra("TRIGGER_REASON") ?: "MINDFUL PAUSE // BREATHE"
        val appContextText = intent?.getStringExtra("APP_CONTEXT") ?: ""
        activePackageName = intent?.getStringExtra("PACKAGE_NAME")
        snoozeRequested = false

        startForegroundNotification(triggerReason)
        showOverlay(triggerReason, appContextText)
        return START_NOT_STICKY
    }

    private fun startForegroundNotification(reason: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Mindful Breathing Pause",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active while the guided breathing pause is displayed"
            }
            nm.createNotificationChannel(channel)
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            FOREGROUND_NOTIF_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_deskbot)
            .setContentTitle("DeskBot Mindful Pause")
            .setContentText(reason)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FOREGROUND_NOTIF_ID,
                notif,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(FOREGROUND_NOTIF_ID, notif)
        }
    }

    private fun showOverlay(reason: String, appContextText: String) {
        if (composeView != null) return
        isOverlayActive = true

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // Play-safe flags: never trap system back/home/emergency calls
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@BreathingOverlayService)
            setViewTreeSavedStateRegistryOwner(this@BreathingOverlayService)
            setContent {
                OverlayBreathingContent(
                    reason = reason,
                    appContextText = appContextText,
                    onDone = {
                        snoozeRequested = false
                        stopSelf()
                    },
                    onSnooze2Min = {
                        snoozeRequested = true
                        stopSelf()
                    },
                    onDismiss = {
                        snoozeRequested = false
                        stopSelf()
                    }
                )
            }
        }

        composeView = view
        try {
            windowManager.addView(view, params)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach breathing overlay view", e)
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isOverlayActive = false
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        composeView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        composeView = null

        val pkg = activePackageName
        if (!pkg.isNullOrBlank()) {
            val now = System.currentTimeMillis()
            val adjustedTs = if (snoozeRequested) {
                // Re-trigger in 2 minutes instead of waiting full 5-minute cooldown
                now - (COOLDOWN_MS - SNOOZE_MS)
            } else {
                now
            }
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = DeskBotDatabase.getDatabase(applicationContext)
                    db.appBlockingRuleDao().updateLastHijackTimestamp(pkg, adjustedTs)
                    Log.i(TAG, "Updated cooldown timestamp (snooze=$snoozeRequested) for $pkg")
                } catch (e: Exception) {
                    Log.e(TAG, "Error updating cooldown timestamp for $pkg", e)
                }
            }
        }
    }
}

@Composable
fun OverlayBreathingContent(
    reason: String,
    appContextText: String = "",
    onDone: () -> Unit = {},
    onSnooze2Min: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var selectedPattern by remember { mutableStateOf(BreathingPattern.BOX_4444) }
    var elapsedSeconds by remember(selectedPattern) { mutableStateOf(0) }
    var hapticEnabled by remember { mutableStateOf(true) }
    var soundEnabled by remember { mutableStateOf(false) }

    val totalCycles = 3
    val tickState = remember(elapsedSeconds, selectedPattern) {
        BreathingExerciseEngine.computeTickState(elapsedSeconds, selectedPattern, totalCycles)
    }

    val haptic = LocalHapticFeedback.current
    val toneGenerator = remember {
        try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35)
        } catch (_: Exception) {
            null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                toneGenerator?.release()
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(selectedPattern) {
        while (!tickState.isComplete) {
            delay(1000L)
            elapsedSeconds++
        }
    }

    LaunchedEffect(tickState.phase, tickState.cycleIndex) {
        if (tickState.isComplete) return@LaunchedEffect
        if (hapticEnabled) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        if (soundEnabled) {
            try {
                val tone = when (tickState.phase) {
                    BreathingPhase.INHALE -> ToneGenerator.TONE_PROP_BEEP
                    BreathingPhase.EXHALE -> ToneGenerator.TONE_PROP_ACK
                    else -> ToneGenerator.TONE_PROP_PROMPT
                }
                toneGenerator?.startTone(tone, 80)
            } catch (_: Exception) {}
        }
    }

    val breathScale = remember { Animatable(0.58f) }
    LaunchedEffect(tickState.phase, selectedPattern) {
        val durMs = (tickState.phaseDurationSec * 1000).coerceAtLeast(300)
        when (tickState.phase) {
            BreathingPhase.INHALE ->
                breathScale.animateTo(1.0f, tween(durMs, easing = FastOutSlowInEasing))
            BreathingPhase.HOLD ->
                breathScale.snapTo(1.0f)
            BreathingPhase.EXHALE ->
                breathScale.animateTo(0.58f, tween(durMs, easing = FastOutSlowInEasing))
            BreathingPhase.REST ->
                breathScale.snapTo(0.58f)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "dotMatrixReticle")
    val reticleRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "reticleRotation"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DotMatrixColors.Bg.copy(alpha = 0.94f))
            .padding(horizontal = DotMatrixSpacing.ScreenMargin),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(DotMatrixSpacing.CardRadius))
                .background(DotMatrixColors.Card)
                .border(1.dp, DotMatrixColors.HairlineStrong, RoundedCornerShape(DotMatrixSpacing.CardRadius))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top violation / session header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DESKBOT OS // RESET",
                        style = DotMatrixType.SectionTitle.copy(color = DotMatrixColors.Accent)
                    )
                    Text(
                        text = reason.uppercase(),
                        style = DotMatrixType.RowTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (appContextText.isNotBlank()) {
                        Text(
                            text = appContextText,
                            style = DotMatrixType.RowMeta.copy(color = DotMatrixColors.Warn),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(DotMatrixColors.Raised)
                        .border(1.dp, DotMatrixColors.Hairline, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (tickState.isComplete) "DONE" else "CYCLE ${tickState.cycleIndex}/${tickState.totalCycles}",
                        style = DotMatrixType.ChipLabel.copy(
                            color = if (tickState.isComplete) DotMatrixColors.Ok else DotMatrixColors.Accent
                        )
                    )
                }
            }

            // Pattern selector pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BreathingPattern.entries.forEach { pattern ->
                    val selected = pattern == selectedPattern
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(if (selected) DotMatrixColors.AccentTint else DotMatrixColors.Raised)
                            .border(
                                1.dp,
                                if (selected) DotMatrixColors.Accent else DotMatrixColors.Hairline,
                                CircleShape
                            )
                            .clickable {
                                selectedPattern = pattern
                                elapsedSeconds = 0
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = pattern.label,
                            style = DotMatrixType.ChipLabel.copy(
                                color = if (selected) DotMatrixColors.Accent else DotMatrixColors.TextSecondary
                            )
                        )
                    }
                }
            }

            // Smooth Tactile Dot Matrix Breathing Ring
            Box(
                modifier = Modifier.size(192.dp),
                contentAlignment = Alignment.Center
            ) {
                val hairlineColor = DotMatrixColors.Hairline
                val okColor = DotMatrixColors.Ok
                val accentColor = DotMatrixColors.Accent
                val textSecondaryColor = DotMatrixColors.TextSecondary
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.minDimension / 2.35f
                    val ringInset = 10f

                    drawArc(
                        color = hairlineColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = 2.dp.toPx()),
                        size = Size(size.width - ringInset * 2f, size.height - ringInset * 2f),
                        topLeft = Offset(ringInset, ringInset)
                    )
                    drawArc(
                        color = if (tickState.isComplete) okColor else accentColor,
                        startAngle = -90f,
                        sweepAngle = tickState.overallProgress * 360f,
                        useCenter = false,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        size = Size(size.width - ringInset * 2f, size.height - ringInset * 2f),
                        topLeft = Offset(ringInset, ringInset)
                    )

                    val currentRadius = (maxRadius * breathScale.value).coerceIn(48f, maxRadius)
                    val phaseColor = when (tickState.phase) {
                        BreathingPhase.INHALE -> accentColor
                        BreathingPhase.HOLD -> okColor
                        BreathingPhase.EXHALE -> accentColor
                        BreathingPhase.REST -> textSecondaryColor
                    }

                    drawCircle(
                        color = phaseColor.copy(alpha = 0.14f),
                        radius = currentRadius * 1.18f,
                        center = center
                    )
                    drawCircle(
                        color = phaseColor,
                        radius = currentRadius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )

                    val rotRad = reticleRotation * (Math.PI / 180.0)
                    for (i in 0 until 12) {
                        val angle = (i * 30.0) * (Math.PI / 180.0) + rotRad
                        val dotX = center.x + currentRadius * cos(angle).toFloat()
                        val dotY = center.y + currentRadius * sin(angle).toFloat()
                        drawCircle(
                            color = if (i % 3 == 0) okColor else accentColor,
                            radius = if (i % 3 == 0) 3.5f else 2f,
                            center = Offset(dotX, dotY)
                        )
                    }
                }

                Column(
                    modifier = Modifier.widthIn(max = 104.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (tickState.isComplete) "DONE" else tickState.phase.label,
                        fontSize = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        color = DotMatrixColors.TextPrimary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    if (!tickState.isComplete) {
                        Text(
                            text = "${tickState.phaseSecondsLeft}s",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = DotMatrixColors.Accent,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                    Text(
                        text = if (tickState.isComplete) "Reset complete" else tickState.phase.cue,
                        fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace,
                        color = DotMatrixColors.TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 2
                    )
                }
            }

            // Optional Haptic & Sound toggles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(DotMatrixColors.Raised)
                        .border(
                            1.dp,
                            if (hapticEnabled) DotMatrixColors.Ok.copy(alpha = 0.6f) else DotMatrixColors.Hairline,
                            CircleShape
                        )
                        .clickable { hapticEnabled = !hapticEnabled },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (hapticEnabled) "HAPTICS · ON" else "HAPTICS · OFF",
                        style = DotMatrixType.ChipLabel.copy(
                            color = if (hapticEnabled) DotMatrixColors.Ok else DotMatrixColors.TextSecondary
                        )
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(DotMatrixColors.Raised)
                        .border(
                            1.dp,
                            if (soundEnabled) DotMatrixColors.Accent.copy(alpha = 0.6f) else DotMatrixColors.Hairline,
                            CircleShape
                        )
                        .clickable { soundEnabled = !soundEnabled },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (soundEnabled) "SOUND · ON" else "SOUND · OFF",
                        style = DotMatrixType.ChipLabel.copy(
                            color = if (soundEnabled) DotMatrixColors.Accent else DotMatrixColors.TextSecondary
                        )
                    )
                }
            }

            // Play-safe, honest exit actions
            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DotMatrixSpacing.PrimaryButtonHeight),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DotMatrixColors.Accent,
                    contentColor = DotMatrixColors.OnAccent
                )
            ) {
                Text(
                    text = "DONE BREATHING",
                    style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.OnAccent)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSnooze2Min,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.HairlineStrong)
                ) {
                    Text(
                        text = "SNOOZE 2M",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.Warn)
                    )
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, DotMatrixColors.Hairline)
                ) {
                    Text(
                        text = "DISMISS",
                        style = DotMatrixType.ChipLabel.copy(color = DotMatrixColors.TextSecondary)
                    )
                }
            }
        }
    }
}
