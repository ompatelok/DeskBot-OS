package com.deskbot.os.ui

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object DotMatrixColors {
    val Bg = Color(0xFF0A0D11)
    val Card = Color(0xFF10151B)
    val Raised = Color(0xFF151C24)
    val Hairline = Color(0xFF1E2630)
    val HairlineStrong = Color(0xFF2B3644)
    val TextPrimary = Color(0xFFEDEFF2)
    val TextSecondary = Color(0xFF9AA6B2)
    val TextInactive = Color(0xFF8793A0)
    val Accent = Color(0xFF00F0FF)
    val AccentBorder = Color(0x4000F0FF) // 25% #00F0FF hairline
    val AccentTint = Color(0xFF0A3B40)
    val OnAccent = Color(0xFF001417)
    val Ok = Color(0xFFA3E635)
    val Warn = Color(0xFFFBBF24)
    val Bad = Color(0xFFFF6B6B)
    val OfflineTint = Color(0xFF5B6270)
    val OledLit = Color(0xFFEAF6FF)
}

object DotMatrixSpacing {
    val ScreenMargin = 16.dp
    val CardPadding = 16.dp
    val CardGap = 12.dp
    val SectionGap = 24.dp
    val ListRowHeight = 56.dp
    val ChipHeight = 32.dp
    val PrimaryButtonHeight = 52.dp
    val CardRadius = 14.dp
    val SheetRadius = 28.dp
    val OledBezelRadius = 6.dp
}

object DotMatrixType {
    val TelemetryHero = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        letterSpacing = (-0.02).sp,
        color = DotMatrixColors.TextPrimary
    )

    val TelemetryValue = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        color = DotMatrixColors.TextPrimary
    )

    val SectionTitle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        letterSpacing = 0.88.sp, // +8% tracking on 11sp
        color = DotMatrixColors.TextSecondary
    )

    val ChipLabel = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        letterSpacing = 0.80.sp, // +8% tracking on 10sp
        color = DotMatrixColors.TextPrimary
    )

    val RowTitle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        color = DotMatrixColors.TextPrimary
    )

    val RowMeta = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        color = DotMatrixColors.TextSecondary
    )

    val BodySans = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = DotMatrixColors.TextSecondary
    )

    val BodySansTitle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = DotMatrixColors.TextPrimary
    )
}

private val DotMatrixDarkScheme = darkColorScheme(
    primary = DotMatrixColors.Accent,
    onPrimary = DotMatrixColors.OnAccent,
    background = DotMatrixColors.Bg,
    onBackground = DotMatrixColors.TextPrimary,
    surface = DotMatrixColors.Card,
    onSurface = DotMatrixColors.TextPrimary,
    surfaceVariant = DotMatrixColors.Raised,
    onSurfaceVariant = DotMatrixColors.TextSecondary,
    outline = DotMatrixColors.Hairline,
    error = DotMatrixColors.Bad
)

@Composable
fun DeskBotDotMatrixTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DotMatrixDarkScheme,
        content = content
    )
}

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1.0f
            )
            scale == 0f
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Hardware status LED:
 * - Online: Solid #00F0FF 8dp dot with subtle 2s breathing alpha (0.6f..1.0f), respecting reduced motion.
 * - Offline / Standalone: Hollow #FBBF24 8dp ring.
 */
@Composable
fun DotLed(
    isOnline: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
    onlineColor: Color = DotMatrixColors.Accent,
    offlineColor: Color = DotMatrixColors.Warn
) {
    val reducedMotion = rememberReducedMotion()
    val alpha = if (isOnline && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "led_breathe")
        val animatedAlpha by transition.animateFloat(
            initialValue = 0.6f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "led_alpha"
        )
        animatedAlpha
    } else {
        1.0f
    }

    Canvas(
        modifier = modifier
            .size(size)
            .alpha(if (isOnline) alpha else 1f)
    ) {
        val r = this.size.minDimension / 2f
        if (isOnline) {
            drawCircle(color = onlineColor, radius = r)
        } else {
            drawCircle(
                color = offlineColor,
                radius = r - 1.dp.toPx() / 2f,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    }
}

@Composable
fun DotMatrixCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color = DotMatrixColors.Card,
    borderColor: Color = DotMatrixColors.Hairline,
    cornerRadius: Dp = DotMatrixSpacing.CardRadius,
    contentPadding: Dp = DotMatrixSpacing.CardPadding,
    contentAlpha: Float = 1f,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(contentAlpha)
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun DotMatrixChip(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = DotMatrixColors.TextPrimary,
    backgroundColor: Color = DotMatrixColors.Raised,
    borderColor: Color = DotMatrixColors.Hairline,
    leadingDot: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val clickableModifier = if (onClick != null) {
        modifier.clickable(onClick = onClick)
    } else {
        modifier
    }

    Row(
        modifier = clickableModifier
            .height(DotMatrixSpacing.ChipHeight)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.dp, borderColor, CircleShape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (leadingDot != null) {
            leadingDot()
        }
        Text(
            text = text.uppercase(),
            style = DotMatrixType.ChipLabel.copy(color = textColor),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun <T> DotMatrixSegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    activeContainerColorFor: (T) -> Color = { DotMatrixColors.AccentTint },
    activeBorderColorFor: (T) -> Color = { DotMatrixColors.Accent },
    activeTextColorFor: (T) -> Color = { DotMatrixColors.Accent }
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(DotMatrixColors.Bg)
            .border(1.dp, DotMatrixColors.Hairline, CircleShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) activeContainerColorFor(value) else Color.Transparent)
                    .then(
                        if (isSelected) {
                            Modifier.border(1.dp, activeBorderColorFor(value), CircleShape)
                        } else Modifier
                    )
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.uppercase(),
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (isSelected) activeTextColorFor(value) else DotMatrixColors.TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Applies a subtle haptic click (TextHandleMove) on tap and LongPress haptic on long press.
 * Usage: Modifier.dotMatrixHaptic(onClick = { ... }, onLongClick = { ... })
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.dotMatrixHaptic(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier {
    val haptic = LocalHapticFeedback.current
    return this.combinedClickable(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        onLongClick = if (onLongClick != null) {
            {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongClick()
            }
        } else null
    )
}
