package com.deskbot.os.ui

import android.app.Activity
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
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.deskbot.os.data.ThemeMode

data class DeskBotPalette(
    val bg: Color,
    val card: Color,
    val raised: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textInactive: Color,
    val accent: Color,
    val accentBorder: Color,
    val accentTint: Color,
    val onAccent: Color,
    val ok: Color,
    val warn: Color,
    val bad: Color,
    val offlineTint: Color,
    val oledLit: Color
)

private val DarkDotMatrixPalette = DeskBotPalette(
    bg = Color(0xFF0A0D11),
    card = Color(0xFF10151B),
    raised = Color(0xFF151C24),
    hairline = Color(0xFF1E2630),
    hairlineStrong = Color(0xFF2B3644),
    textPrimary = Color(0xFFEDEFF2),
    textSecondary = Color(0xFF9AA6B2),
    textInactive = Color(0xFF8793A0),
    accent = Color(0xFF00F0FF),
    accentBorder = Color(0x4000F0FF),
    accentTint = Color(0xFF0A3B40),
    onAccent = Color(0xFF001417),
    ok = Color(0xFFA3E635),
    warn = Color(0xFFFBBF24),
    bad = Color(0xFFFF6B6B),
    offlineTint = Color(0xFF5B6270),
    oledLit = Color(0xFFEAF6FF)
)

private val LightDotMatrixPalette = DeskBotPalette(
    bg = Color(0xFFF4F6F9),
    card = Color(0xFFFFFFFF),
    raised = Color(0xFFEBEFF5),
    hairline = Color(0xFFDCE2EA),
    hairlineStrong = Color(0xFFC2CBD6),
    textPrimary = Color(0xFF111827),
    textSecondary = Color(0xFF4B5563),
    textInactive = Color(0xFF6B7280),
    accent = Color(0xFF007A8C),
    accentBorder = Color(0x4D007A8C),
    accentTint = Color(0xFFE0F4F7),
    onAccent = Color(0xFFFFFFFF),
    ok = Color(0xFF2E7D32),
    warn = Color(0xFFB45309),
    bad = Color(0xFFC62828),
    offlineTint = Color(0xFF6B7280),
    oledLit = Color(0xFFEAF6FF)
)

val LocalDeskBotColors = staticCompositionLocalOf { DarkDotMatrixPalette }

object DotMatrixColors {
    val Bg: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.bg
    val Card: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.card
    val Raised: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.raised
    val Hairline: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.hairline
    val HairlineStrong: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.hairlineStrong
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.textSecondary
    val TextInactive: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.textInactive
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.accent
    val AccentBorder: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.accentBorder
    val AccentTint: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.accentTint
    val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.onAccent
    val Ok: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.ok
    val Warn: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.warn
    val Bad: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.bad
    val OfflineTint: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.offlineTint
    val OledLit: Color @Composable @ReadOnlyComposable get() = LocalDeskBotColors.current.oledLit

    // Fixed hardware OLED bezel & pixel colors (always dark OLED screen regardless of app theme)
    val OledBezel = Color(0xFF12151A)
    val OledScreenBg = Color(0xFF0A0D11)
    val OledBorder = Color(0xFF2B3644)
    val OledLitFixed = Color(0xFFEAF6FF)
    val OledAccentFixed = Color(0xFF00F0FF)
    val OledWarnFixed = Color(0xFFFBBF24)
    val OledLabelMuted = Color(0xFF9AA6B2)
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
    val TelemetryHero: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontFeatureSettings = "tnum",
            fontWeight = FontWeight.Bold,
            fontSize = 44.sp,
            letterSpacing = (-0.02).sp,
            color = DotMatrixColors.TextPrimary
        )

    val TelemetryValue: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontFeatureSettings = "tnum",
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = DotMatrixColors.TextPrimary
        )

    val SectionTitle: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            letterSpacing = 0.6.sp,
            color = DotMatrixColors.TextSecondary
        )

    val ChipLabel: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 0.4.sp,
            color = DotMatrixColors.TextPrimary
        )

    val RowTitle: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            color = DotMatrixColors.TextPrimary
        )

    val RowMeta: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            color = DotMatrixColors.TextSecondary
        )

    val BodySans: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = DotMatrixColors.TextSecondary
        )

    val BodySansTitle: TextStyle
        @Composable @ReadOnlyComposable get() = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            color = DotMatrixColors.TextPrimary
        )
}

@Composable
fun DeskBotDotMatrixTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val palette = if (themeMode == ThemeMode.LIGHT) LightDotMatrixPalette else DarkDotMatrixPalette
    val colorScheme = if (themeMode == ThemeMode.LIGHT) {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.raised,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
            error = palette.bad
        )
    } else {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.raised,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
            error = palette.bad
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val isLight = themeMode == ThemeMode.LIGHT
                window.statusBarColor = palette.bg.toArgb()
                window.navigationBarColor = palette.bg.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = isLight
                controller.isAppearanceLightNavigationBars = isLight
            }
        }
    }

    CompositionLocalProvider(LocalDeskBotColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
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
    activeContainerColorFor: ((T) -> Color)? = null,
    activeBorderColorFor: ((T) -> Color)? = null,
    activeTextColorFor: ((T) -> Color)? = null
) {
    val defaultContainer = DotMatrixColors.AccentTint
    val defaultBorder = DotMatrixColors.Accent
    val defaultText = DotMatrixColors.Accent
    val resolveContainer = activeContainerColorFor ?: { defaultContainer }
    val resolveBorder = activeBorderColorFor ?: { defaultBorder }
    val resolveText = activeTextColorFor ?: { defaultText }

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
                    .background(if (isSelected) resolveContainer(value) else Color.Transparent)
                    .then(
                        if (isSelected) {
                            Modifier.border(1.dp, resolveBorder(value), CircleShape)
                        } else Modifier
                    )
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label.uppercase(),
                    style = DotMatrixType.ChipLabel.copy(
                        color = if (isSelected) resolveText(value) else DotMatrixColors.TextSecondary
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
