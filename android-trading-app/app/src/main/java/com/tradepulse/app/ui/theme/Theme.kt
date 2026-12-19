package com.tradepulse.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tradepulse.app.model.Signal

val Bull = Color(0xFF22C55E)
val BullStrong = Color(0xFF16A34A)
val Bear = Color(0xFFEF4444)
val BearStrong = Color(0xFFDC2626)
val Neutral = Color(0xFFF59E0B)
val Accent = Color(0xFF60A5FA)

fun signalColor(s: Signal): Color = when (s) {
    Signal.STRONG_BUY -> BullStrong
    Signal.BUY -> Bull
    Signal.HOLD -> Neutral
    Signal.SELL -> Bear
    Signal.STRONG_SELL -> BearStrong
}

fun scoreColor(score: Double): Color = when {
    score >= 0.1 -> Bull
    score <= -0.1 -> Bear
    else -> Neutral
}

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF0B1220),
    secondary = Bull,
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF0B1220),
    onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF16213A),
    onSurfaceVariant = Color(0xFF9CA3AF),
    surfaceContainer = Color(0xFF111A2E),
    surfaceContainerHigh = Color(0xFF16213A),
    surfaceContainerHighest = Color(0xFF1E2A45),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF1F2A40),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    secondary = BullStrong,
    background = Color(0xFFF6F7FB),
    surface = Color(0xFFF6F7FB),
    surfaceVariant = Color(0xFFFFFFFF),
    onSurfaceVariant = Color(0xFF6B7280),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFEFF2F8),
    outlineVariant = Color(0xFFE5E7EB),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
)

@Composable
fun TradePulseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
